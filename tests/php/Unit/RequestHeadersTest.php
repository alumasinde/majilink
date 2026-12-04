<?php
declare(strict_types=1);

namespace MajiLink\Tests\Unit;

use MajiLink\Http\Request;
use PHPUnit\Framework\TestCase;

/**
 * Shared hosting can drop the Authorization header before PHP runs, which signs
 * every app user out. The app also sends X-Authorization; both must work.
 */
final class RequestHeadersTest extends TestCase
{
    private array $server;

    protected function setUp(): void
    {
        $this->server = $_SERVER;
        foreach (array_keys($_SERVER) as $key) {
            if (str_contains($key, 'AUTHORIZATION')) {
                unset($_SERVER[$key]);
            }
        }
        $_SERVER['REQUEST_URI'] = '/api/v1/auth/me';
        $_SERVER['REQUEST_METHOD'] = 'GET';
    }

    protected function tearDown(): void
    {
        $_SERVER = $this->server;
    }

    public function testReadsTheStandardHeader(): void
    {
        $_SERVER['HTTP_AUTHORIZATION'] = 'Bearer abc';
        self::assertSame('abc', Request::fromGlobals()->bearer());
    }

    public function testFallsBackToXAuthorizationWhenTheHostStripsAuthorization(): void
    {
        $_SERVER['HTTP_X_AUTHORIZATION'] = 'Bearer xyz';
        self::assertSame('xyz', Request::fromGlobals()->bearer());
    }

    public function testStandardHeaderWinsWhenBothArrive(): void
    {
        $_SERVER['HTTP_AUTHORIZATION'] = 'Bearer abc';
        $_SERVER['HTTP_X_AUTHORIZATION'] = 'Bearer xyz';
        self::assertSame('abc', Request::fromGlobals()->bearer());
    }

    public function testNoTokenMeansNoBearer(): void
    {
        self::assertNull(Request::fromGlobals()->bearer());
    }
}
