<?php
declare(strict_types=1);

/**
 * Checks and repairs an admin-portal (staff) account.
 *
 *   php bin/staff.php check  you@example.com          explain why the login fails
 *   php bin/staff.php reset  you@example.com          set a new password, make the account
 *                                                     admin, activate it and lift the lockout
 *   php bin/staff.php create you@example.com 0712345678 First Last
 *                                                     create a new admin account
 *
 * The password is typed at a hidden prompt (or read from STAFF_PASSWORD when the
 * host has no interactive terminal); it never goes on the command line, where it
 * would land in the shell history.
 */

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit;
}

require dirname(__DIR__) . '/bootstrap.php';

use MajiLink\Services\OtpService;
use MajiLink\Support\Db;
use MajiLink\Support\Hashing;
use MajiLink\Support\RateLimiter;

const STAFF_ROLES = ['admin', 'support'];

function out(string $line = ''): void
{
    fwrite(STDOUT, $line . PHP_EOL);
}

function fail(string $line): never
{
    fwrite(STDERR, $line . PHP_EOL);
    exit(1);
}

function ask_password(): string
{
    $fromEnv = getenv('STAFF_PASSWORD');
    if (is_string($fromEnv) && $fromEnv !== '') {
        return $fromEnv;
    }
    $hide = DIRECTORY_SEPARATOR === '/' && function_exists('shell_exec') && stream_isatty(STDIN);
    $read = static function (string $prompt) use ($hide): string {
        fwrite(STDOUT, $prompt);
        if ($hide) {
            shell_exec('stty -echo');
        }
        $value = rtrim((string) fgets(STDIN), "\r\n");
        if ($hide) {
            shell_exec('stty echo');
            fwrite(STDOUT, PHP_EOL);
        }
        return $value;
    };
    $first = $read('New password (8+ characters): ');
    if (mb_strlen($first) < 8) {
        fail('Password must be at least 8 characters.');
    }
    if ($read('Repeat password: ') !== $first) {
        fail('Passwords do not match.');
    }
    return $first;
}

function staff_roles(int $userId): array
{
    return array_column(
        Db::all('SELECT r.name FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = ?', [$userId]),
        'name'
    );
}

function grant_admin(int $userId): void
{
    $roleId = Db::value('SELECT id FROM roles WHERE name = ?', ['admin']);
    if ($roleId === null) {
        fail('The "admin" role is missing. Run: php database/seeders/seed.php --defaults');
    }
    Db::run('INSERT IGNORE INTO user_roles (user_id, role_id) VALUES (?, ?)', [$userId, (int) $roleId]);
}

function lift_lockout(string $email): void
{
    RateLimiter::clear('admin.login.email', $email);
}

$command = $argv[1] ?? '';
$email = mb_strtolower(trim((string) ($argv[2] ?? '')));
if (!in_array($command, ['check', 'reset', 'create'], true) || !filter_var($email, FILTER_VALIDATE_EMAIL)) {
    fail("Usage:\n  php bin/staff.php check  EMAIL\n  php bin/staff.php reset  EMAIL\n  php bin/staff.php create EMAIL PHONE FIRST LAST");
}

$user = Db::one('SELECT * FROM users WHERE LOWER(email) = ?', [$email]);

if ($command === 'check') {
    if ($user === null) {
        out("No account has the email {$email}.");
        out('Fix: php bin/staff.php create ' . $email . ' PHONE FIRST LAST');
        exit(1);
    }
    $roles = staff_roles((int) $user['id']);
    $problems = [];
    if ($user['email'] !== $email) {
        $problems[] = "The stored email is \"{$user['email']}\" (capital letters); the portal looks it up in lower case.";
    }
    if ((int) $user['is_active'] !== 1) {
        $problems[] = 'The account is deactivated.';
    }
    if (array_intersect($roles, STAFF_ROLES) === []) {
        $problems[] = 'The account has no admin or support role (roles: ' . ($roles === [] ? 'none' : implode(', ', $roles)) . ').';
    }
    if (empty($user['password_hash'])) {
        $problems[] = 'The account has no password.';
    } elseif (!in_array(password_get_info($user['password_hash'])['algoName'] ?? 'unknown', ['bcrypt', 'argon2id', 'argon2i'], true)) {
        $problems[] = 'The stored password is not a recognised hash.';
    } elseif (str_starts_with($user['password_hash'], '$argon2') && !in_array(PASSWORD_ARGON2ID, password_algos(), true)) {
        $problems[] = 'The password was hashed with Argon2, which this server\'s PHP cannot check.';
    }
    out("Account #{$user['id']}: {$user['first_name']} {$user['last_name']}, roles: " . ($roles === [] ? 'none' : implode(', ', $roles)));
    if ($problems === []) {
        out('Nothing wrong with the account itself, so the password typed is the likely problem.');
        out('After 5 wrong tries the portal also locks that email for 5 minutes.');
    } else {
        foreach ($problems as $problem) {
            out('- ' . $problem);
        }
    }
    out('Fix: php bin/staff.php reset ' . $email);
    exit($problems === [] ? 0 : 1);
}

if ($command === 'reset') {
    if ($user === null) {
        fail("No account has the email {$email}. Use: php bin/staff.php create {$email} PHONE FIRST LAST");
    }
    $password = ask_password();
    Db::update('users', [
        'email'         => $email,
        'password_hash' => Hashing::make($password),
        'is_active'     => 1,
    ], 'id = ?', [$user['id']]);
    if (array_intersect(staff_roles((int) $user['id']), STAFF_ROLES) === []) {
        grant_admin((int) $user['id']);
    }
    lift_lockout($email);
    out("Done. Sign in at /admin/login as {$email} with the new password.");
    exit(0);
}

// create
$phone = (new OtpService())->normalize((string) ($argv[3] ?? ''));
$first = trim((string) ($argv[4] ?? ''));
$last = trim((string) ($argv[5] ?? ''));
if ($user !== null) {
    fail("{$email} already has an account. Use: php bin/staff.php reset {$email}");
}
if ($phone === '' || $first === '' || $last === '') {
    fail('Usage: php bin/staff.php create EMAIL PHONE FIRST LAST');
}
if (Db::value('SELECT 1 FROM users WHERE phone = ?', [$phone]) !== null) {
    fail("The phone {$phone} already belongs to another account.");
}
$password = ask_password();
$id = Db::insert('users', [
    'first_name'        => $first,
    'last_name'         => $last,
    'phone'             => $phone,
    'email'             => $email,
    'password_hash'     => Hashing::make($password),
    'is_active'         => 1,
    'phone_verified_at' => gmdate('Y-m-d H:i:s'),
    'email_verified_at' => gmdate('Y-m-d H:i:s'),
]);
grant_admin($id);
lift_lockout($email);
out("Admin account created. Sign in at /admin/login as {$email}.");
