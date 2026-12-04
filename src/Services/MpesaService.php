<?php
declare(strict_types=1);

namespace MajiLink\Services;

use MajiLink\Http\HttpException;
use MajiLink\Support\Config;

/**
 * Safaricom Daraja STK Push. When MPESA_SIMULATE is on (local development only)
 * a simulated checkout id is returned so the callback flow can be exercised.
 */
final class MpesaService
{
    public function isSimulated(): bool
    {
        return (bool) Config::get('mpesa')['simulate'];
    }

    public function isConfigured(): bool
    {
        $config = (array) Config::get('mpesa');
        return $config['consumer_key'] !== '' && $config['consumer_secret'] !== ''
            && $config['shortcode'] !== '' && $config['passkey'] !== '';
    }

    /**
     * Secret that must accompany every callback. Daraja posts to the exact URL we
     * give it, so the secret travels as a query parameter on that URL.
     */
    public function callbackSecret(): string
    {
        return (string) (Config::get('mpesa')['callback_secret'] ?? '');
    }

    public function callbackUrl(): string
    {
        $config = (array) Config::get('mpesa');
        $url = $config['callback_url'] ?: (rtrim((string) Config::get('url'), '/') . '/api/v1/callbacks/mpesa');
        $secret = $this->callbackSecret();
        if ($secret !== '') {
            $url .= (str_contains($url, '?') ? '&' : '?') . 'key=' . rawurlencode($secret);
        }
        return $url;
    }

    /** M-Pesa only accepts whole shillings. */
    public static function wholeShillings(int $amountCents): int
    {
        return intdiv($amountCents + 99, 100);
    }

    public function stkPush(string $phone, int $amountCents, string $accountRef, string $description): array
    {
        if ($this->isSimulated()) {
            return [
                'checkout_request_id' => 'SIM-' . strtoupper(bin2hex(random_bytes(6))),
                'merchant_request_id' => 'SIM-MR-' . strtoupper(bin2hex(random_bytes(4))),
                'customer_message'    => 'Simulated STK push. The callback will mark this paid.',
                'simulated'           => true,
            ];
        }
        if (!$this->isConfigured()) {
            throw new HttpException(503, 'mpesa_not_configured', 'M-Pesa is not configured yet. Pay cash for this order.');
        }

        if ($this->callbackSecret() === '') {
            throw new HttpException(503, 'mpesa_not_configured', 'M-Pesa is not configured yet. Pay cash for this order.');
        }

        $config = (array) Config::get('mpesa');
        $base = $this->baseUrl();
        $token = $this->accessToken($base, (string) $config['consumer_key'], (string) $config['consumer_secret']);
        if ($token === null) {
            throw new HttpException(502, 'mpesa_auth_failed', 'M-Pesa authentication failed. Try cash or retry.');
        }

        [$timestamp, $password] = $this->credentials();
        $msisdn = preg_replace('/\D+/', '', $phone) ?? '';
        if (str_starts_with($msisdn, '0')) {
            $msisdn = '254' . substr($msisdn, 1);
        }

        $payload = [
            'BusinessShortCode' => $config['shortcode'],
            'Password'          => $password,
            'Timestamp'         => $timestamp,
            'TransactionType'   => 'CustomerPayBillOnline',
            'Amount'            => self::wholeShillings($amountCents),
            'PartyA'            => $msisdn,
            'PartyB'            => $config['shortcode'],
            'PhoneNumber'       => $msisdn,
            'CallBackURL'       => $this->callbackUrl(),
            'AccountReference'  => mb_substr($accountRef, 0, 12),
            'TransactionDesc'   => mb_substr($description, 0, 60),
        ];

        $response = $this->post($base . '/mpesa/stkpush/v1/processrequest', $payload, $token);
        if ($response === null || !isset($response['CheckoutRequestID'])) {
            $message = $response['errorMessage'] ?? 'M-Pesa did not accept the request.';
            throw new HttpException(502, 'mpesa_push_failed', (string) $message);
        }
        return [
            'checkout_request_id' => $response['CheckoutRequestID'],
            'merchant_request_id' => $response['MerchantRequestID'] ?? null,
            'customer_message'    => $response['CustomerMessage'] ?? 'Check your phone for the M-Pesa prompt.',
            'simulated'           => false,
        ];
    }

    /**
     * Asks Daraja for the final result of an STK push (used to reconcile payments
     * whose callback never arrived). Returns null while the result is unknown,
     * otherwise ['result_code' => int, 'result_desc' => string].
     */
    public function queryStatus(string $checkoutRequestId): ?array
    {
        if ($this->isSimulated() || !$this->isConfigured()) {
            return null;
        }
        $config = (array) Config::get('mpesa');
        $base = $this->baseUrl();
        $token = $this->accessToken($base, (string) $config['consumer_key'], (string) $config['consumer_secret']);
        if ($token === null) {
            return null;
        }
        [$timestamp, $password] = $this->credentials();
        $response = $this->post($base . '/mpesa/stkpushquery/v1/query', [
            'BusinessShortCode' => $config['shortcode'],
            'Password'          => $password,
            'Timestamp'         => $timestamp,
            'CheckoutRequestID' => $checkoutRequestId,
        ], $token);
        if ($response === null || !isset($response['ResultCode']) || !is_numeric($response['ResultCode'])) {
            // Still processing, or Daraja could not answer: try again later.
            return null;
        }
        return [
            'result_code' => (int) $response['ResultCode'],
            'result_desc' => (string) ($response['ResultDesc'] ?? ''),
        ];
    }

    private function baseUrl(): string
    {
        return (Config::get('mpesa')['env'] ?? '') === 'production' ? 'https://api.safaricom.co.ke' : 'https://sandbox.safaricom.co.ke';
    }

    /** Daraja expects the timestamp in Kenyan time (EAT, UTC+3). */
    private function credentials(): array
    {
        $config = (array) Config::get('mpesa');
        $timestamp = (new \DateTimeImmutable('now', new \DateTimeZone('Africa/Nairobi')))->format('YmdHis');
        $password = base64_encode((string) $config['shortcode'] . (string) $config['passkey'] . $timestamp);
        return [$timestamp, $password];
    }

    private function accessToken(string $base, string $key, string $secret): ?string
    {
        $ch = curl_init($base . '/oauth/v1/generate?grant_type=client_credentials');
        curl_setopt_array($ch, [
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_TIMEOUT        => 10,
            CURLOPT_USERPWD        => $key . ':' . $secret,
        ]);
        $raw = curl_exec($ch);
        curl_close($ch);
        if (!is_string($raw)) {
            return null;
        }
        $decoded = json_decode($raw, true);
        return is_array($decoded) ? ($decoded['access_token'] ?? null) : null;
    }

    private function post(string $url, array $payload, string $token): ?array
    {
        $ch = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_POST           => true,
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_TIMEOUT        => 15,
            CURLOPT_HTTPHEADER     => ['Authorization: Bearer ' . $token, 'Content-Type: application/json'],
            CURLOPT_POSTFIELDS     => json_encode($payload),
        ]);
        $raw = curl_exec($ch);
        curl_close($ch);
        if (!is_string($raw)) {
            return null;
        }
        $decoded = json_decode($raw, true);
        return is_array($decoded) ? $decoded : null;
    }
}
