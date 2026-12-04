<?php
declare(strict_types=1);

namespace MajiLink\Services;

use MajiLink\Http\HttpException;
use MajiLink\Support\Db;
use MajiLink\Support\Money;
use MajiLink\Support\Validator;

final class PaymentService
{
    public function __construct(
        private readonly MpesaService $mpesa = new MpesaService(),
        private readonly WalletService $wallet = new WalletService(),
        private readonly NotificationService $notifications = new NotificationService(),
        private readonly AuditService $audit = new AuditService()
    ) {
    }

    public function initiateStk(int $customerId, int $orderId, ?string $phone): array
    {
        $order = (new OrderService())->row($orderId);
        if ((int) $order['customer_id'] !== $customerId) {
            throw HttpException::notFound('Order not found.');
        }
        if (!in_array($order['status_name'], OrderService::PAYABLE_STATUSES, true)) {
            throw HttpException::conflict('This order is closed.');
        }
        if (($order['payment_method'] ?? '') !== 'M-Pesa') {
            throw HttpException::conflict('This order is set to cash payment.');
        }
        if (($order['payment_status'] ?? '') === 'Paid') {
            throw HttpException::conflict('This order is already paid.');
        }

        $msisdn = $phone ?? $order['customer_phone'];
        if (!preg_match('/^(\+?254|0)[17]\d{8}$/', (string) $msisdn) && !preg_match('/^(254|\+254)[17]\d{8}$/', (string) $msisdn)) {
            // OrderService stores the customer's saved phone; normalise anything else.
            $normalised = (new OtpService())->normalize((string) $msisdn);
            if (!preg_match('/^\+254[17]\d{8}$/', $normalised)) {
                throw HttpException::validation(['phone' => 'Enter a valid M-Pesa phone number.']);
            }
            $msisdn = $normalised;
        }

        $amountCents = Money::cents($order['total']);
        $push = $this->mpesa->stkPush((string) $msisdn, $amountCents, $order['order_no'], 'MajiLink water delivery');
        $pendingId = $this->paymentStatusId('Pending');
        $paidId = $this->paymentStatusId('Paid');

        Db::transaction(function () use ($order, $msisdn, $push, $pendingId, $paidId, $amountCents): void {
            // Every prompt is kept: if the customer completes an earlier one after
            // retrying, its callback still finds this payment.
            Db::insert('mpesa_requests', [
                'payment_id'          => $order['payment_id'],
                'checkout_request_id' => $push['checkout_request_id'],
                'amount'              => Money::decimal(MpesaService::wholeShillings($amountCents) * 100),
                'phone'               => (string) $msisdn,
            ]);
            Db::update('payments', [
                'status_id'                 => $pendingId,
                'phone'                     => (string) $msisdn,
                'mpesa_checkout_request_id' => $push['checkout_request_id'],
            ], 'id = ? AND status_id <> ?', [$order['payment_id'], $paidId]);
        });

        return [
            'payment_id'         => (int) $order['payment_id'],
            'checkout_request_id'=> $push['checkout_request_id'],
            'message'            => $push['customer_message'],
            'simulated'          => $push['simulated'],
            'amount'             => $order['total'],
        ];
    }

    /**
     * Daraja callback. Only accepted with the shared secret from the callback URL
     * (MPESA_CALLBACK_SECRET), and a success is only recorded when the amount paid
     * matches the amount requested. Idempotent: a repeated callback for an
     * already-paid payment is acknowledged without crediting anyone twice.
     */
    public function handleCallback(array $payload, ?string $secret): array
    {
        $expected = $this->mpesa->callbackSecret();
        // Simulated payments (local development only, never production) may skip
        // the secret; anything touching real money must present it.
        $allowUnsigned = $expected === '' && $this->mpesa->isSimulated();
        if (!$allowUnsigned && ($expected === '' || $secret === null || !hash_equals($expected, $secret))) {
            throw new HttpException(403, 'forbidden', 'Callback rejected.');
        }

        $body = $payload['Body']['stkCallback'] ?? null;
        if (!is_array($body)) {
            throw HttpException::badRequest('Malformed M-Pesa callback.');
        }
        $checkoutId = (string) ($body['CheckoutRequestID'] ?? '');
        if ($checkoutId === '') {
            throw HttpException::badRequest('Callback is missing CheckoutRequestID.');
        }

        $request = Db::one('SELECT * FROM mpesa_requests WHERE checkout_request_id = ?', [$checkoutId]);
        if ($request === null) {
            // Acknowledge unknown callbacks so Safaricom stops retrying.
            return ['ok' => true, 'ignored' => true];
        }
        $raw = (string) json_encode($payload, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);

        $resultCode = (int) ($body['ResultCode'] ?? 1);
        if ($resultCode !== 0) {
            return $this->recordFailure($request, $raw);
        }

        $items = [];
        foreach ($body['CallbackMetadata']['Item'] ?? [] as $item) {
            if (isset($item['Name'])) {
                $items[$item['Name']] = $item['Value'] ?? null;
            }
        }
        $receipt = isset($items['MpesaReceiptNumber']) ? (string) $items['MpesaReceiptNumber'] : null;
        $paidCents = isset($items['Amount']) && is_numeric($items['Amount']) ? Money::cents($items['Amount']) : null;
        if ($paidCents === null || $paidCents < Money::cents($request['amount'])) {
            $this->audit->record(null, 'payments.amount_mismatch', 'payments', (int) $request['payment_id'], [
                'checkout_request_id' => $checkoutId,
                'expected'            => $request['amount'],
                'received'            => $items['Amount'] ?? null,
            ]);
            return ['ok' => true, 'ignored' => true];
        }

        return $this->recordSuccess((int) $request['payment_id'], $receipt, $raw);
    }

    /**
     * Cron: asks Daraja about prompts that never got a callback (lost callbacks,
     * downtime), so a paid order is not left showing "Pending" forever.
     */
    public function reconcilePending(): int
    {
        if ($this->mpesa->isSimulated() || !$this->mpesa->isConfigured()) {
            return 0;
        }
        $rows = Db::all(
            "SELECT r.* FROM mpesa_requests r
             JOIN payments p ON p.id = r.payment_id AND p.mpesa_checkout_request_id = r.checkout_request_id
             JOIN payment_statuses ps ON ps.id = p.status_id
             WHERE ps.name = 'Pending'
               AND r.created_at < DATE_SUB(UTC_TIMESTAMP(), INTERVAL 2 MINUTE)
               AND r.created_at > DATE_SUB(UTC_TIMESTAMP(), INTERVAL 1 DAY)
             ORDER BY r.id LIMIT 20"
        );
        $settled = 0;
        foreach ($rows as $request) {
            $result = $this->mpesa->queryStatus((string) $request['checkout_request_id']);
            if ($result === null) {
                continue;
            }
            $raw = (string) json_encode(['stk_query' => $result]);
            if ($result['result_code'] === 0) {
                $this->recordSuccess((int) $request['payment_id'], null, $raw);
            } else {
                $this->recordFailure($request, $raw);
            }
            $settled++;
        }
        return $settled;
    }

    /** Used by the admin portal to settle a stuck callback manually. */
    public function markPaidManually(int $paymentId, int $adminId, ?string $receipt, ?string $ip = null): void
    {
        $payment = $this->paymentWithMethod($paymentId);
        if ($payment['method'] !== 'M-Pesa') {
            throw HttpException::conflict('Cash payments are settled when the order is delivered.');
        }
        if ($payment['status'] === 'Paid') {
            throw HttpException::conflict('That payment is already paid.');
        }
        $receipt = $receipt !== null ? trim($receipt) : '';
        if ($receipt === '') {
            throw HttpException::validation(['mpesa_receipt' => 'Enter the M-Pesa receipt number.']);
        }
        $result = $this->recordSuccess($paymentId, $receipt, null);
        if (($result['status'] ?? '') !== 'Paid') {
            throw HttpException::conflict('That payment is already paid.');
        }
        $this->audit->record($adminId, 'payments.mark_paid', 'payments', $paymentId, ['receipt' => $receipt], $ip);
    }

    /**
     * Records a refund. The money itself is returned to the customer through the
     * M-Pesa portal (reversal or B2C); this keeps the books in step: the vendor
     * gives back exactly what their wallet was credited for the order, if anything.
     */
    public function refund(int $paymentId, int $adminId, ?string $reason, ?string $ip = null): void
    {
        $payment = $this->paymentWithMethod($paymentId);
        if ($payment['method'] !== 'M-Pesa') {
            throw HttpException::conflict('Only M-Pesa payments can be refunded here.');
        }
        if ($payment['status'] !== 'Paid') {
            throw HttpException::conflict('Only paid payments can be refunded.');
        }
        $paidId = $this->paymentStatusId('Paid');
        $refundedId = $this->paymentStatusId('Refunded');

        Db::transaction(function () use ($payment, $paymentId, $paidId, $refundedId, $reason): void {
            $changed = Db::update('payments', ['status_id' => $refundedId], 'id = ? AND status_id = ?', [$paymentId, $paidId]);
            if ($changed !== 1) {
                throw HttpException::conflict('This payment was already refunded.');
            }
            $order = Db::one('SELECT * FROM orders WHERE id = ?', [$payment['order_id']]);
            if ($order === null) {
                return;
            }
            $credited = $this->wallet->entryAmountCents((int) $order['vendor_id'], (int) $order['id'], 'Order earning');
            if ($credited !== null && $credited > 0) {
                $this->wallet->debit(
                    (int) $order['vendor_id'],
                    'Refund',
                    (int) $order['id'],
                    $credited,
                    'Refund for ' . $order['order_no'] . ($reason ? ' — ' . $reason : '')
                );
            }
        });
        $this->audit->record($adminId, 'payments.refund', 'payments', $paymentId, ['reason' => $reason], $ip);
    }

    public function listForAdmin(?string $status = null, ?string $method = null, ?string $search = null): array
    {
        $sql = 'SELECT p.*, ps.name AS status, pm.name AS method, o.order_no, o.total AS order_total, os.name AS order_status,
                       CONCAT(u.first_name, " ", u.last_name) AS customer_name, v.business_name
                FROM payments p
                JOIN payment_statuses ps ON ps.id = p.status_id
                JOIN payment_methods pm ON pm.id = p.method_id
                JOIN orders o ON o.id = p.order_id
                JOIN order_statuses os ON os.id = o.status_id
                JOIN users u ON u.id = o.customer_id
                JOIN vendors v ON v.id = o.vendor_id
                WHERE 1 = 1';
        $params = [];
        if ($status !== null && $status !== '') {
            $sql .= ' AND ps.name = ?';
            $params[] = $status;
        }
        if ($method !== null && $method !== '') {
            $sql .= ' AND pm.name = ?';
            $params[] = $method;
        }
        if ($search !== null && $search !== '') {
            $sql .= ' AND (o.order_no LIKE ? OR p.mpesa_receipt LIKE ? OR p.mpesa_checkout_request_id LIKE ? OR u.phone LIKE ?)';
            $term = '%' . $search . '%';
            array_push($params, $term, $term, $term, $term);
        }
        $sql .= ' ORDER BY p.id DESC LIMIT 200';
        return Db::all($sql, $params);
    }

    /**
     * Marks the payment paid (once) and, if the order was already delivered,
     * credits the vendor. A payment that lands on an order that can no longer be
     * delivered is flagged for a refund instead of credited.
     */
    private function recordSuccess(int $paymentId, ?string $receipt, ?string $raw): array
    {
        $paidId = $this->paymentStatusId('Paid');

        $orderId = Db::value('SELECT order_id FROM payments WHERE id = ?', [$paymentId]);
        if ($orderId === null) {
            return ['ok' => true, 'ignored' => true];
        }

        $outcome = Db::transaction(function () use ($paymentId, $orderId, $paidId, $receipt, $raw): array {
            // Lock order, then payment: the same order the delivery path takes, so
            // a delivery happening right now is settled by exactly one of the two.
            $order = Db::one(
                'SELECT o.*, s.name AS status_name FROM orders o
                 JOIN order_statuses s ON s.id = o.status_id WHERE o.id = ? FOR UPDATE',
                [$orderId]
            );
            $payment = Db::one('SELECT * FROM payments WHERE id = ? FOR UPDATE', [$paymentId]);
            if ($payment === null) {
                return ['ok' => true, 'ignored' => true];
            }
            if ((int) $payment['status_id'] === $paidId) {
                return ['ok' => true, 'duplicate' => true];
            }
            $update = ['status_id' => $paidId, 'mpesa_receipt' => $receipt ?? $payment['mpesa_receipt']];
            if ($raw !== null) {
                $update['raw_callback'] = $raw;
            }
            Db::update('payments', $update, 'id = ?', [$paymentId]);

            if ($order !== null && $order['status_name'] === 'Delivered') {
                $this->wallet->creditOrderEarning($order);
            }
            return ['ok' => true, 'status' => 'Paid', 'receipt' => $update['mpesa_receipt'], '_order' => $order];
        });

        $order = $outcome['_order'] ?? null;
        unset($outcome['_order']);
        if ($order !== null) {
            $this->notifyPaid($order, in_array($order['status_name'], OrderService::PAYABLE_STATUSES, true) || $order['status_name'] === 'Delivered');
        }
        return $outcome;
    }

    private function recordFailure(array $request, string $raw): array
    {
        $failedId = $this->paymentStatusId('Failed');
        $paidId = $this->paymentStatusId('Paid');
        // Only the latest prompt decides a failure: a cancelled earlier prompt must
        // not fail a newer one the customer is completing right now.
        $changed = Db::update(
            'payments',
            ['status_id' => $failedId, 'raw_callback' => $raw],
            'id = ? AND status_id <> ? AND mpesa_checkout_request_id = ?',
            [$request['payment_id'], $paidId, $request['checkout_request_id']]
        );
        if ($changed === 1) {
            $customerId = Db::value('SELECT o.customer_id FROM payments p JOIN orders o ON o.id = p.order_id WHERE p.id = ?', [$request['payment_id']]);
            $orderId = Db::value('SELECT order_id FROM payments WHERE id = ?', [$request['payment_id']]);
            if ($customerId !== null) {
                $this->notifications->send(
                    (int) $customerId,
                    'M-Pesa payment failed',
                    'We could not confirm your payment. Try again or pay cash on delivery.',
                    ['type' => 'payment_failed', 'order_id' => (string) $orderId]
                );
            }
        }
        return ['ok' => true, 'status' => 'Failed'];
    }

    private function notifyPaid(array $order, bool $orderIsLive): void
    {
        $orderId = (int) $order['id'];
        if (!$orderIsLive) {
            $this->audit->record(null, 'payments.refund_needed', 'orders', $orderId, ['order_status' => $order['status_name']]);
            $this->notifications->send(
                (int) $order['customer_id'],
                'Refund on the way',
                'We received KES ' . $order['total'] . ' for ' . $order['order_no'] . ', but the order is ' . strtolower($order['status_name']) . '. It will be refunded.',
                ['type' => 'payment_refund_pending', 'order_id' => (string) $orderId]
            );
            return;
        }
        $this->notifications->send(
            (int) $order['customer_id'],
            'Payment received',
            'M-Pesa confirmed KES ' . $order['total'] . ' for ' . $order['order_no'] . '.',
            ['type' => 'payment_paid', 'order_id' => (string) $orderId]
        );
        $vendorUser = Db::value('SELECT user_id FROM vendors WHERE id = ?', [$order['vendor_id']]);
        if ($vendorUser !== null) {
            $this->notifications->notifyVendorUser(
                (int) $vendorUser,
                'Payment received',
                'KES ' . $order['total'] . ' paid by M-Pesa for ' . $order['order_no'] . '.',
                ['type' => 'payment_paid', 'order_id' => (string) $orderId]
            );
        }
    }

    private function paymentWithMethod(int $paymentId): array
    {
        $payment = Db::one(
            'SELECT p.*, pm.name AS method, ps.name AS status FROM payments p
             JOIN payment_methods pm ON pm.id = p.method_id
             JOIN payment_statuses ps ON ps.id = p.status_id
             WHERE p.id = ?',
            [$paymentId]
        );
        if ($payment === null) {
            throw HttpException::notFound('Payment not found.');
        }
        return $payment;
    }

    private function paymentStatusId(string $name): int
    {
        return (int) Db::value('SELECT id FROM payment_statuses WHERE name = ?', [$name]);
    }
}
