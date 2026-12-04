<?php
declare(strict_types=1);

namespace MajiLink\Http;

final class Request
{
    private ?array $json = null;

    public function __construct(
        public readonly string $method,
        public readonly string $path,
        public readonly array $query = [],
        public readonly array $post = [],
        public readonly array $files = [],
        public readonly array $headers = []
    ) {
    }

    public static function fromGlobals(): self
    {
        $path = parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH) ?: '/';
        $headers = [];
        foreach ($_SERVER as $key => $value) {
            if (str_starts_with($key, 'HTTP_')) {
                $name = strtolower(str_replace('_', '-', substr($key, 5)));
                $headers[$name] = $value;
            }
        }
        if (isset($_SERVER['CONTENT_TYPE'])) {
            $headers['content-type'] = $_SERVER['CONTENT_TYPE'];
        }
        if (isset($_SERVER['X_CSRF_TOKEN'])) {
            $headers['x-csrf-token'] = $_SERVER['X_CSRF_TOKEN'];
        }
        // Apache/PHP-CGI hides the bearer token: .htaccess maps it to HTTP_AUTHORIZATION,
        // and mod_rewrite duplicates it as REDIRECT_HTTP_AUTHORIZATION.
        foreach (['HTTP_AUTHORIZATION', 'REDIRECT_HTTP_AUTHORIZATION'] as $key) {
            if (isset($_SERVER[$key]) && $_SERVER[$key] !== '') {
                $headers['authorization'] = (string) $_SERVER[$key];
            }
        }
        if (!isset($headers['authorization']) && function_exists('getallheaders')) {
            foreach (getallheaders() as $name => $value) {
                if (strtolower((string) $name) === 'authorization' && $value !== '') {
                    $headers['authorization'] = (string) $value;
                }
            }
        }
        // Some shared hosts drop the Authorization header whatever .htaccess says.
        // The app also sends the token as X-Authorization, which nothing strips.
        if (!isset($headers['authorization']) && !empty($headers['x-authorization'])) {
            $headers['authorization'] = (string) $headers['x-authorization'];
        }
        return new self(
            strtoupper($_SERVER['REQUEST_METHOD'] ?? 'GET'),
            rawurldecode($path),
            $_GET,
            $_POST,
            $_FILES,
            $headers
        );
    }

    public function isJson(): bool
    {
        return str_contains(strtolower($this->header('content-type') ?? ''), 'application/json');
    }

    public function json(): array
    {
        if ($this->json === null) {
            $raw = file_get_contents('php://input') ?: '';
            $decoded = $raw === '' ? [] : json_decode($raw, true);
            if (!is_array($decoded)) {
                throw new HttpException(400, 'invalid_json', 'Request body must be valid JSON.');
            }
            $this->json = $decoded;
        }
        return $this->json;
    }

    /** Body inputs: JSON first, then form fields. */
    public function data(): array
    {
        if ($this->isJson()) {
            return $this->json();
        }
        return $this->post ?: $this->json();
    }

    public function input(string $key, mixed $default = null): mixed
    {
        $data = $this->data();
        return $data[$key] ?? $default;
    }

    public function query(string $key, mixed $default = null): mixed
    {
        return $this->query[$key] ?? $default;
    }

    public function header(string $name): ?string
    {
        return $this->headers[strtolower($name)] ?? null;
    }

    public function bearer(): ?string
    {
        $header = $this->header('authorization');
        if ($header && preg_match('/^Bearer\s+(.+)$/i', $header, $m)) {
            return trim($m[1]);
        }
        return null;
    }

    /**
     * The client address. X-Forwarded-For is only honoured when the direct peer
     * is a proxy listed in TRUSTED_PROXIES; otherwise any caller could pick a
     * fresh "IP" per request and walk straight past every rate limit.
     */
    public function ip(): string
    {
        $remote = (string) ($_SERVER['REMOTE_ADDR'] ?? '0.0.0.0');
        $trusted = (array) \MajiLink\Support\Config::get('trusted_proxies', []);
        if ($trusted === [] || !in_array($remote, $trusted, true)) {
            return $remote;
        }
        $forwarded = (string) ($this->header('x-forwarded-for') ?? '');
        // Walk right to left and return the first hop that is not one of our proxies.
        $hops = array_reverse(array_filter(array_map('trim', explode(',', $forwarded))));
        foreach ($hops as $hop) {
            if (!in_array($hop, $trusted, true) && filter_var($hop, FILTER_VALIDATE_IP) !== false) {
                return $hop;
            }
        }
        return $remote;
    }

    public function file(string $key): ?array
    {
        $file = $this->files[$key] ?? null;
        if (!$file || ($file['error'] ?? UPLOAD_ERR_NO_FILE) !== UPLOAD_ERR_OK) {
            return null;
        }
        return $file;
    }
}
