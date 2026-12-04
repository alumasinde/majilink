<?php
declare(strict_types=1);

namespace MajiLink\Services;

use MajiLink\Support\Db;
use MajiLink\Support\Money;

final class WalletService
{
    public function balanceCents(int $vendorId): int
    {
        $balance = Db::value('SELECT balance FROM vendor_wallets WHERE vendor_id = ?', [$vendorId]);
        return Money::cents($balance ?? 0);
    }

    /**
     * Ledger entries tied to an order are unique per (vendor, order, type), so
     * these return false instead of writing a second entry for the same order.
     */
    public function credit(int $vendorId, string $typeName, ?int $orderId, int $amountCents, string $note): bool
    {
        return $this->apply($vendorId, $typeName, $orderId, abs($amountCents), $note);
    }

    public function debit(int $vendorId, string $typeName, ?int $orderId, int $amountCents, string $note): bool
    {
        return $this->apply($vendorId, $typeName, $orderId, -abs($amountCents), $note);
    }

    /**
     * Credits the vendor for a delivered, M-Pesa-paid order: the order total less
     * commission. Safe to call from both the delivery and the payment path; only
     * the first call writes.
     */
    public function creditOrderEarning(array $order): bool
    {
        $net = Money::cents($order['total']) - Money::cents($order['commission_amount']);
        return $this->credit(
            (int) $order['vendor_id'],
            'Order earning',
            (int) $order['id'],
            $net,
            'M-Pesa earnings for ' . $order['order_no'] . ' (net of commission)'
        );
    }

    public function hasEntry(int $vendorId, int $orderId, string $typeName): bool
    {
        return $this->entryAmountCents($vendorId, $orderId, $typeName) !== null;
    }

    /** Signed amount of the order's ledger entry of that type, or null when there is none. */
    public function entryAmountCents(int $vendorId, int $orderId, string $typeName): ?int
    {
        $amount = Db::value(
            'SELECT w.amount FROM wallet_transactions w
             JOIN transaction_types t ON t.id = w.type_id
             WHERE w.vendor_id = ? AND w.order_id = ? AND t.name = ? LIMIT 1',
            [$vendorId, $orderId, $typeName]
        );
        return $amount === null ? null : Money::cents($amount);
    }

    /**
     * Locks the vendor's wallet row for the rest of the current transaction and
     * returns its balance. Callers that check a balance and then act on it (payout
     * requests) must hold this lock so two requests cannot both pass the check.
     */
    public function lockBalanceCents(int $vendorId): int
    {
        Db::run('INSERT IGNORE INTO vendor_wallets (vendor_id, balance) VALUES (?, 0)', [$vendorId]);
        $row = Db::one('SELECT balance FROM vendor_wallets WHERE vendor_id = ? FOR UPDATE', [$vendorId]);
        return Money::cents($row['balance'] ?? 0);
    }

    /** Sum of payouts that are requested or approved but not yet paid out. */
    public function pendingPayoutsCents(int $vendorId): int
    {
        return Money::cents(Db::value(
            "SELECT COALESCE(SUM(p.amount), 0) FROM payouts p
             JOIN payout_statuses s ON s.id = p.status_id
             WHERE p.vendor_id = ? AND s.name IN ('Requested', 'Approved')",
            [$vendorId]
        ));
    }

    public function summary(int $vendorId): array
    {
        $balance = $this->balanceCents($vendorId);
        $pending = $this->pendingPayoutsCents($vendorId);

        // Earnings are what the vendor keeps from delivered orders (cash and
        // M-Pesa alike), counted by the Kenyan calendar day (UTC+3).
        $earned = static fn (string $since): int => Money::cents(Db::value(
            "SELECT COALESCE(SUM(o.total - o.commission_amount), 0) FROM orders o
             JOIN order_statuses s ON s.id = o.status_id
             WHERE o.vendor_id = ? AND s.name = 'Delivered' AND o.delivered_at >= {$since}",
            [$vendorId]
        ));
        // Midnight in Nairobi, expressed in UTC.
        $todayStart = "CONVERT_TZ(DATE(CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+03:00')), '+03:00', '+00:00')";

        return [
            'balance'         => Money::decimal($balance),
            'pending_payouts' => Money::decimal($pending),
            'available'       => Money::decimal(max(0, $balance - $pending)),
            'earned_today'    => Money::decimal($earned($todayStart)),
            'earned_week'     => Money::decimal($earned('DATE_SUB(UTC_TIMESTAMP(), INTERVAL 7 DAY)')),
        ];
    }

    public function transactions(int $vendorId, int $limit = 100): array
    {
        $rows = Db::all(
            'SELECT w.id, t.name AS type, w.amount, w.balance_after, w.note, w.order_id, w.created_at
             FROM wallet_transactions w
             JOIN transaction_types t ON t.id = w.type_id
             WHERE w.vendor_id = ?
             ORDER BY w.id DESC LIMIT ' . (int) $limit,
            [$vendorId]
        );
        foreach ($rows as &$row) {
            $row['amount_display'] = Money::display(Money::cents($row['amount']));
        }
        return $rows;
    }

    private function apply(int $vendorId, string $typeName, ?int $orderId, int $deltaCents, string $note): bool
    {
        $typeId = Db::value('SELECT id FROM transaction_types WHERE name = ?', [$typeName]);
        if ($typeId === null) {
            throw new \RuntimeException('Unknown transaction type: ' . $typeName);
        }

        return (bool) Db::transaction(function () use ($vendorId, $typeId, $orderId, $deltaCents, $note): bool {
            $balance = $this->lockBalanceCents($vendorId) + $deltaCents;

            // Insert the ledger row first: the unique key on (vendor, order, type)
            // rejects a second entry for the same order before the balance moves.
            try {
                Db::insert('wallet_transactions', [
                    'vendor_id'     => $vendorId,
                    'type_id'       => $typeId,
                    'order_id'      => $orderId,
                    'amount'        => Money::decimal($deltaCents),
                    'balance_after' => Money::decimal($balance),
                    'note'          => mb_substr($note, 0, 255),
                ]);
            } catch (\PDOException $e) {
                if ($orderId !== null && (int) ($e->errorInfo[1] ?? 0) === 1062) {
                    return false;
                }
                throw $e;
            }
            Db::update('vendor_wallets', ['balance' => Money::decimal($balance)], 'vendor_id = ?', [$vendorId]);
            return true;
        });
    }
}
