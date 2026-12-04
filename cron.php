<?php
declare(strict_types=1);

/**
 * Run every minute from cron:
 *   * * * * * php /path/to/majilink/cron.php >> /path/to/storage/logs/cron.log 2>&1
 */

require __DIR__ . '/bootstrap.php';

use MajiLink\Services\OrderService;
use MajiLink\Services\PaymentService;
use MajiLink\Services\RecurringService;
use MajiLink\Services\SettingsService;
use MajiLink\Support\Db;

// One run at a time: a slow run that overlaps the next minute's would expire,
// repeat and reconcile the same rows twice.
$lockDir = BASE_PATH . '/storage/cache';
if (!is_dir($lockDir)) {
    mkdir($lockDir, 0775, true);
}
$lock = fopen($lockDir . '/cron.lock', 'c');
if ($lock === false || !flock($lock, LOCK_EX | LOCK_NB)) {
    echo json_encode(['skipped' => 'previous run still active', 'ran_at' => gmdate('c')]) . PHP_EOL;
    exit(0);
}

$settings = new SettingsService();

// 1. Pending orders past their acceptance window become Expired.
$expired = (new OrderService())->expireStale();

// 2. Due repeat deliveries become fresh Pending orders.
$recurring = (new RecurringService())->runDue();

// 3. M-Pesa prompts whose callback never arrived are checked with Daraja.
$reconciled = (new PaymentService())->reconcilePending();

// 4. Vendors that stopped sending heartbeats go offline.
$offline = Db::run(
    "UPDATE vendors v
     JOIN vendor_application_statuses s ON s.id = v.application_status_id
     SET v.is_online = 0
     WHERE s.name = 'Approved' AND v.is_online = 1
       AND (v.last_heartbeat_at IS NULL OR v.last_heartbeat_at < ?)",
    [$settings->heartbeatCutoff()]
)->rowCount();

echo json_encode([
    'expired_orders'   => $expired,
    'recurring_orders' => $recurring,
    'vendors_offline'  => $offline,
    'payments_reconciled' => $reconciled,
    'ran_at'           => gmdate('c'),
], JSON_PRETTY_PRINT) . PHP_EOL;
