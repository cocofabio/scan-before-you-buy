const WINDOW_MS = 60_000;
const LIMIT = 30;
const MAX_BODY = 750_000;

const ALLOWED_HOSTS = new Set(["api.coingecko.com", "pro-api.coingecko.com"]);
const COIN_ID = /^[a-z0-9](?:[a-z0-9-]{0,98}[a-z0-9])?$/;
const ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
const INDEXES = new Int16Array(128).fill(-1);
for (let i = 0; i < ALPHABET.length; i++) INDEXES[ALPHABET.charCodeAt(i)] = i;

export interface Env {
  COINGECKO_API_KEY?: string;
  COINGECKO_API_BASE?: string;
  COINGECKO_KEY_HEADER?: string;
}

type Bucket = { count: number; resetAt: number };
const buckets = new Map<string, Bucket>();

export function resetRateLimiterForTests(): void {
  buckets.clear();
}

export default {
  fetch(request: Request, env: Env): Promise<Response> {
    return handleRequest(request, env);
  },
};

export async function handleRequest(request: Request, env: Env): Promise<Response> {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: cors() });
  }
  if (request.method !== "GET") {
    return json({ error: "method_not_allowed" }, 405);
  }

  const url = new URL(request.url);
  if (url.pathname === "/health") {
    return json({ ok: true }, 200);
  }

  const ip = request.headers.get("CF-Connecting-IP")?.trim() || "anonymous";
  const limit = takeToken(ip, Date.now());
  if (!limit.allowed) {
    return json(
      { error: "rate_limited" },
      429,
      { "retry-after": String(Math.ceil(limit.retryAfterMs / 1000)) },
    );
  }

  const target = upstreamUrl(url, env);
  if (target instanceof Response) return target;

  const key = env.COINGECKO_API_KEY;
  if (!key) return json({ error: "proxy_misconfigured" }, 500);
  const headerName = env.COINGECKO_KEY_HEADER || "x-cg-demo-api-key";

  let upstream: Response;
  try {
    upstream = await fetch(target, {
      method: "GET",
      redirect: "manual",
      headers: {
        accept: "application/json",
        [headerName]: key,
      },
      signal: AbortSignal.timeout(10_000),
    });
  } catch {
    return json({ error: "upstream_unreachable" }, 502);
  }

  if (upstream.status >= 300 && upstream.status < 400) {
    return json({ error: "upstream_redirect" }, 502);
  }

  const text = await upstream.text();
  if (text.length > MAX_BODY) return json({ error: "upstream_too_large" }, 502);
  if (text.includes(key)) return json({ error: "upstream_rejected" }, 502);

  const headers: Record<string, string> = {
    ...cors(),
    "content-type": upstream.headers.get("content-type") || "application/json; charset=utf-8",
    "x-ratelimit-limit": String(LIMIT),
    "x-ratelimit-remaining": String(limit.remaining),
  };
  if (upstream.status === 200) headers["cache-control"] = "public, max-age=30";
  return new Response(text, { status: upstream.status, headers });
}

function upstreamUrl(url: URL, env: Env): string | Response {
  const base = (env.COINGECKO_API_BASE || "https://api.coingecko.com/api/v3").replace(/\/$/, "");
  if (!allowedBase(base)) return json({ error: "proxy_misconfigured" }, 500);

  if (url.pathname === "/v1/search") {
    const query = url.searchParams.get("query") ?? "";
    if (!validQuery(query)) return json({ error: "bad_query" }, 400);
    return `${base}/search?query=${encodeURIComponent(query.trim())}`;
  }

  const coin = url.pathname.match(/^\/v1\/coins\/([^/]+)$/);
  if (coin) {
    if (!COIN_ID.test(coin[1])) return json({ error: "bad_coin_id" }, 400);
    return (
      `${base}/coins/${coin[1]}` +
      "?localization=false&tickers=true&market_data=true&community_data=false&developer_data=false&sparkline=false"
    );
  }

  const mint = url.pathname.match(/^\/v1\/solana\/([^/]+)$/);
  if (mint) {
    if (!isMint(mint[1])) return json({ error: "bad_mint" }, 400);
    return (
      `${base}/coins/solana/contract/${mint[1]}` +
      "?localization=false&tickers=true&market_data=true&community_data=false&developer_data=false&sparkline=false"
    );
  }

  return json({ error: "not_found" }, 404);
}

function allowedBase(base: string): boolean {
  try {
    const parsed = new URL(base);
    return parsed.protocol === "https:" && ALLOWED_HOSTS.has(parsed.hostname) && !parsed.username;
  } catch {
    return false;
  }
}

function validQuery(query: string): boolean {
  const trimmed = query.trim();
  if (trimmed.length < 1 || trimmed.length > 64) return false;
  for (const char of trimmed) {
    if (char.charCodeAt(0) < 32 || "<>{}\\".includes(char)) return false;
  }
  return true;
}

export function isMint(value: string): boolean {
  if (value.length < 32 || value.length > 44) return false;
  try {
    return decodeBase58(value).length === 32;
  } catch {
    return false;
  }
}

function decodeBase58(input: string): Uint8Array {
  const digits = new Uint8Array(input.length);
  for (let i = 0; i < input.length; i++) {
    const code = input.charCodeAt(i);
    const digit = code < 128 ? INDEXES[code] : -1;
    if (digit < 0) throw new Error("invalid");
    digits[i] = digit;
  }
  let zeros = 0;
  while (zeros < digits.length && digits[zeros] === 0) zeros++;
  const decoded = new Uint8Array(input.length);
  let outputStart = decoded.length;
  let inputStart = zeros;
  while (inputStart < digits.length) {
    let remainder = 0;
    for (let i = inputStart; i < digits.length; i++) {
      const acc = remainder * 58 + digits[i];
      digits[i] = Math.floor(acc / 256);
      remainder = acc % 256;
    }
    decoded[--outputStart] = remainder;
    if (digits[inputStart] === 0) inputStart++;
  }
  while (outputStart < decoded.length && decoded[outputStart] === 0) outputStart++;
  const out = new Uint8Array(zeros + (decoded.length - outputStart));
  out.set(decoded.subarray(outputStart), zeros);
  return out;
}

function takeToken(ip: string, now: number): { allowed: boolean; remaining: number; retryAfterMs: number } {
  const current = buckets.get(ip);
  if (!current || now >= current.resetAt) {
    buckets.set(ip, { count: 1, resetAt: now + WINDOW_MS });
    return { allowed: true, remaining: LIMIT - 1, retryAfterMs: 0 };
  }
  if (current.count >= LIMIT) {
    return { allowed: false, remaining: 0, retryAfterMs: current.resetAt - now };
  }
  current.count += 1;
  return { allowed: true, remaining: LIMIT - current.count, retryAfterMs: 0 };
}

function cors(): Record<string, string> {
  return {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "GET, OPTIONS",
    "access-control-allow-headers": "Content-Type, Accept",
    "access-control-max-age": "86400",
  };
}

function json(body: unknown, status: number, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...cors(),
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...extra,
    },
  });
}
