<?php
declare(strict_types=1);

namespace MajiLink\Tests\Service;

use MajiLink\Services\OrderService;
use MajiLink\Services\PaymentService;
use MajiLink\Services\WalletService;
use MajiLink\Support\Config;
use MajiLink\Support\Db;
use MajiLink\Tests\Support\MajiTestCase;

/**
 * M-Pesa money in: callbacks must carry the shared secret and the right amount,
 * every STK prompt stays matchable, and the vendor is only credited for orders
 * that are both paid and delivered.
 */
final class MpesaPaymentTest extends MajiTestCase
{
    private const SECRET = 'test-callback-secret';

    private array $vendor;
    private array $customer;
    private array $mpesaConfig;
    private OrderService $orders;
    private PaymentService $payments;

    protected function setUp(): void
    {
        parent::setUp();
        $this->mpesaConfig = (array) Config::get('mpesa');
        Config::setValue('mpesa', array_merge($this->mpesaConfig, ['simulate' => true, 'callback_secret' => self::SECRET]));

        $this->vendor = $this->createVendor();
        $this->customer = $this->createUser('customer');
        $this->orders = new OrderService();
        $this->payments = new PaymentService();
    }

    protected function tearDown(): void
    {
        Config::setValue('mpesa', $this->mpesaConfig);
        parent::tearDown();
    }

    private function placeMpesaOrder(int $quantity = 2): array
    {
        $location = $this->createLocation(
            (int) $this->customer['id'],
            (float) $this->vendor['base_lat'],
            (float) $this->vendor['base_lng']
        );
        return $this->orders->create((int) $this->customer['id'], [
            'vendor_id'      => (int) $this->vendor['id'],
            'location_id'    => (int) $location['id'],
            'quantity'       => $quantity,
            'payment_method' => 'M-Pesa',
        ]);
    }

    private function stk(array $order): string
    {
        return $this->payments->initiateStk((int) $this->customer['id'], (int) $order['id'], '0712345678')['checkout_request_id'];
    }

    private function darajaCallback(string $checkoutId, int $resultCode = 0, ?int $amount = 170, string $receipt = 'RCP123'): array
    {
        $body = ['CheckoutRequestID' => $checkoutId, 'ResultCode' => $resultCode, 'ResultDesc' => 'test'];
        if ($resultCode === 0) {
            $body['CallbackMetadata'] = ['Item' => [
                ['Name' => 'Amount', 'Value' => $amount],
                ['Name' => 'MpesaReceiptNumber', 'Value' => $receipt],
            ]];
        }
        return ['Body' => ['stkCallback' => $body]];
    }

    private function paymentStatus(int $orderId): string
    {
        return (string) Db::value(
            'SELECT ps.name FROM payments p JOIN payment_statuses ps ON ps.id = p.status_id WHERE p.order_id = ?',
            [$orderId]
        );
    }

    private function balance(): int
    {
        return (new WalletService())->balanceCents((int) $this->vendor['id']);
    }

    public function testCallbackWithoutTheSecretIsRejected(): void
    {
        $order = $this->placeMpesaOrder();
        $checkout = $this->stk($order);

        $this->assertHttpStatus(403, fn () => $this->payments->handleCallback($this->darajaCallback($checkout), null));
        $this->assertHttpStatus(403, fn () => $this->payments->handleCallback($this->darajaCallback($checkout), 'guess'));
        $this->assertSame('Pending', $this->paymentStatus((int) $order['id']));
    }

    public function testPaidOrderIsCreditedOnDeliveryNotBefore(): void
    {
        $order = $this->placeMpesaOrder();
        $this->payments->handleCallback($this->darajaCallback($this->stk($order)), self::SECRET);

        $this->assertSame('Paid', $this->paymentStatus((int) $order['id']));
        $this->assertSame(0, $this->balance());

        $this->orders->accept((int) $this->vendor['id'], (int) $order['id']);
        $this->orders->markDelivered((int) $this->vendor['id'], (int) $order['id']);
        $this->assertSame(15800, $this->balance());
    }

    public function testPaymentConfirmedAfterDeliveryCreditsTheVendor(): void
    {
        $order = $this->placeMpesaOrder();
        $checkout = $this->stk($order);
        $this->orders->accept((int) $this->vendor['id'], (int) $order['id']);
        $this->orders->markDelivered((int) $this->vendor['id'], (int) $order['id']);
        $this->assertSame(0, $this->balance());

        $this->payments->handleCallback($this->darajaCallback($checkout), self::SECRET);
        $this->payments->handleCallback($this->darajaCallback($checkout), self::SECRET); // Safaricom retry

        $this->assertSame(15800, $this->balance());
    }

    public function testShortPaymentIsNotAccepted(): void
    {
        $order = $this->placeMpesaOrder();
        $result = $this->payments->handleCallback($this->darajaCallback($this->stk($order), 0, 1), self::SECRET);

        $this->assertTrue($result['ignored'] ?? false);
        $this->assertSame('Pending', $this->paymentStatus((int) $order['id']));
    }

    public function testAnEarlierPromptStillCountsAfterARetry(): void
    {
        $order = $this->placeMpesaOrder();
        $first = $this->stk($order);
        $second = $this->stk($order);

        // The customer cancels the second prompt but completes the first one.
        $this->payments->handleCallback($this->darajaCallback($second, 1032), self::SECRET);
        $this->assertSame('Failed', $this->paymentStatus((int) $order['id']));
        $this->payments->handleCallback($this->darajaCallback($first), self::SECRET);

        $this->assertSame('Paid', $this->paymentStatus((int) $order['id']));
    }

    public function testAFailedOldPromptDoesNotFailTheNewOne(): void
    {
        $order = $this->placeMpesaOrder();
        $first = $this->stk($order);
        $this->stk($order);

        $this->payments->handleCallback($this->darajaCallback($first, 1032), self::SECRET);

        $this->assertSame('Pending', $this->paymentStatus((int) $order['id']));
    }

    public function testClosedOrdersCannotBePaid(): void
    {
        $order = $this->placeMpesaOrder();
        $this->orders->decline((int) $this->vendor['id'], (int) $order['id'], 'Out of water');

        $this->assertHttpStatus(409, fn () => $this->stk($order));
    }

    public function testPaymentForACancelledOrderIsNeverCreditedAndIsFlaggedForRefund(): void
    {
        $order = $this->placeMpesaOrder();
        $checkout = $this->stk($order);
        $this->orders->cancelByCustomer((int) $this->customer['id'], (int) $order['id']);

        $this->payments->handleCallback($this->darajaCallback($checkout), self::SECRET);

        $this->assertSame('Paid', $this->paymentStatus((int) $order['id']));
        $this->assertSame(0, $this->balance());
        $this->assertSame(1, (int) Db::value("SELECT COUNT(*) FROM audit_logs WHERE action = 'payments.refund_needed'"));
    }

    public function testRefundTakesBackExactlyWhatWasCredited(): void
    {
        $admin = $this->createUser('admin');
        $order = $this->placeMpesaOrder();
        $this->payments->handleCallback($this->darajaCallback($this->stk($order)), self::SECRET);
        $this->orders->accept((int) $this->vendor['id'], (int) $order['id']);
        $this->orders->markDelivered((int) $this->vendor['id'], (int) $order['id']);

        $paymentId = (int) Db::value('SELECT id FROM payments WHERE order_id = ?', [$order['id']]);
        $this->payments->refund($paymentId, (int) $admin['id'], 'Dirty water');

        $this->assertSame(0, $this->balance());
        $this->assertSame('Refunded', $this->paymentStatus((int) $order['id']));
        $this->assertHttpStatus(409, fn () => $this->payments->refund($paymentId, (int) $admin['id'], 'again'));
    }

    public function testManualMarkPaidNeedsAReceiptAndOnlyAppliesToMpesa(): void
    {
        $admin = $this->createUser('admin');
        $order = $this->placeMpesaOrder();
        $paymentId = (int) Db::value('SELECT id FROM payments WHERE order_id = ?', [$order['id']]);

        $this->assertHttpStatus(422, fn () => $this->payments->markPaidManually($paymentId, (int) $admin['id'], ' '));
        $this->payments->markPaidManually($paymentId, (int) $admin['id'], 'MANUAL1');
        $this->assertSame('Paid', $this->paymentStatus((int) $order['id']));
        $this->assertHttpStatus(409, fn () => $this->payments->markPaidManually($paymentId, (int) $admin['id'], 'MANUAL1'));
    }
}
