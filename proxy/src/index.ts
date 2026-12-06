const MAX_BODY = 750_000;
const MAX_RPC_BODY = 32_000;
const MAX_BATCH = 4;
const MAX_ACCOUNTS = 20;
const CACHE_SECONDS = 120;

const ALLOWED_HOSTS = new Set(["api.coingecko.com", "pro-api.coingecko.com"]);
const RPC_METHODS = new Set([
  "getAccountInfo",
  "getMultipleAccounts",
  "getTokenSupply",
  "getTokenLargestAccounts",
  "getEpochInfo",
]);
const COIN_ID = /^[a-z0-9](?:[a-z0-9-]{0,98}[a-z0-9])?$/;
const ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
const INDEXES = new Int16Array(128).fill(-1);
for (let i = 0; i < ALPHABET.length; i++) INDEXES[ALPHABET.charCodeAt(i)] = i;

export interface RateLimiter {
  limit(options: { key: string }): Promise<{ success: boolean }>;
}

export interface Env {
  COINGECKO_API_KEY?: string;
  COINGECKO_API_BASE?: string;
  COINGECKO_KEY_HEADER?: string;
  SOLANA_RPC_URL?: string;
  RATE_LIMITER?: RateLimiter;
}

type RpcCall = {
  jsonrpc?: string;
  id?: number | string;
  method?: string;
  params?: unknown;
};

export default {
  fetch(request: Request, env: Env): Promise<Response> {
    return handleRequest(request, env);
  },
};

export async function handleRequest(request: Request, env: Env): Promise<Response> {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: cors() });
  }

  const url = new URL(request.url);
  if (url.pathname === "/health" && request.method === "GET") {
    return json({ ok: true }, 200);
  }

  const ip = request.headers.get("CF-Connecting-IP")?.trim() || "";
  if (!ip) return json({ error: "missing_client_ip" }, 400);
  const decision = await takeToken(env, ip);
  if (decision === "missing") return json({ error: "proxy_misconfigured" }, 503);
  if (decision === "limited") return json({ error: "rate_limited" }, 429, { "retry-after": "60" });

  if (request.method === "POST" && url.pathname === "/v1/rpc") {
    return handleRpc(request, env);
  }
  if (request.method !== "GET") return json({ error: "method_not_allowed" }, 405);

  const target = upstreamUrl(url, env);
  if (target instanceof Response) return target;

  const cached = await readCache(request);
  if (cached) return cached;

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
    "cache-control": cacheable(url.pathname) && upstream.status === 200
      ? `public, max-age=${CACHE_SECONDS}`
      : "no-store",
  };
  const response = new Response(text, { status: upstream.status, headers });
  if (upstream.status === 200 && cacheable(url.pathname)) {
    await writeCache(request, response.clone());
  }
  return response;
}

async function handleRpc(request: Request, env: Env): Promise<Response> {
  const rpcUrl = env.SOLANA_RPC_URL?.trim() || "";
  const parsedUrl = parseRpcUrl(rpcUrl);
  if (!parsedUrl) return json({ error: "proxy_misconfigured" }, 500);

  const text = await request.text();
  if (text.length > MAX_RPC_BODY) return json({ error: "bad_rpc" }, 413);
  let body: unknown;
  try {
    body = JSON.parse(text);
  } catch {
    return json({ error: "bad_rpc" }, 400);
  }
  if (!validRpc(body)) return json({ error: "bad_rpc" }, 400);

  const secret = secretFromUrl(parsedUrl);
  let upstream: Response;
  try {
    upstream = await fetch(parsedUrl, {
      method: "POST",
      redirect: "manual",
      headers: { accept: "application/json", "content-type": "application/json" },
      body: text,
      signal: AbortSignal.timeout(10_000),
    });
  } catch {
    return json({ error: "upstream_unreachable" }, 502);
  }
  if (upstream.status >= 300 && upstream.status < 400) {
    return json({ error: "upstream_redirect" }, 502);
  }
  const upstreamText = await upstream.text();
  if (secret && upstreamText.includes(secret)) return json({ error: "upstream_rejected" }, 502);
  if (upstreamText.includes(rpcUrl)) return json({ error: "upstream_rejected" }, 502);
  return new Response(upstreamText, {
    status: upstream.status,
    headers: {
      ...cors(),
      "content-type": upstream.headers.get("content-type") || "application/json; charset=utf-8",
      "cache-control": "no-store",
    },
  });
}

function validRpc(body: unknown): boolean {
  const calls = Array.isArray(body) ? body : [body];
  if (Array.isArray(body) && (calls.length < 1 || calls.length > MAX_BATCH)) return false;
  if (!Array.isArray(body) && (body === null || typeof body !== "object")) return false;
  return calls.every((call) => validCall(call));
}

function validCall(value: unknown): boolean {
  if (!value || typeof value !== "object" || Array.isArray(value)) return false;
  const call = value as RpcCall;
  if (typeof call.method !== "string" || !RPC_METHODS.has(call.method)) return false;
  const params = call.params;
  if (call.method === "getEpochInfo") {
    return params === undefined || (Array.isArray(params) && params.length === 0);
  }
  if (!Array.isArray(params) || params.length < 1 || params.length > 2) return false;
  if (call.method === "getMultipleAccounts") {
    const accounts = params[0];
    if (!Array.isArray(accounts) || accounts.length < 1 || accounts.length > MAX_ACCOUNTS) return false;
    if (!accounts.every((account) => typeof account === "string" && isMint(account))) return false;
  } else if (typeof params[0] !== "string" || !isMint(params[0])) {
    return false;
  }
  if (params.length === 2 && (params[1] === null || typeof params[1] !== "object" || Array.isArray(params[1]))) {
    return false;
  }
  return true;
}

function parseRpcUrl(raw: string): string | null {
  try {
    const url = new URL(raw);
    if (url.protocol !== "https:" || !url.hostname || url.username || url.password) return null;
    return url.toString();
  } catch {
    return null;
  }
}

function secretFromUrl(raw: string): string | null {
  try {
    const url = new URL(raw);
    return url.searchParams.get("api-key") || url.searchParams.get("apiKey");
  } catch {
    return null;
  }
}

function cacheable(pathname: string): boolean {
  return pathname === "/v1/search" || pathname.startsWith("/v1/coins/") || pathname.startsWith("/v1/solana/");
}

interface ResponseCache {
  match(request: Request): Promise<Response | undefined>;
  put(request: Request, response: Response): Promise<void>;
}

function cacheStore(): ResponseCache | null {
  const cachesObject = (globalThis as { caches?: { default?: ResponseCache } }).caches;
  return cachesObject?.default ?? null;
}

async function readCache(request: Request): Promise<Response | null> {
  const cache = cacheStore();
  if (!cache) return null;
  const hit = await cache.match(request);
  return hit ?? null;
}

async function writeCache(request: Request, response: Response): Promise<void> {
  const cache = cacheStore();
  if (!cache) return;
  await cache.put(request, response);
}

async function takeToken(env: Env, ip: string): Promise<"ok" | "limited" | "missing"> {
  if (!env.RATE_LIMITER) return "missing";
  const result = await env.RATE_LIMITER.limit({ key: ip });
  return result.success ? "ok" : "limited";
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

function cors(): Record<string, string> {
  return {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "GET, POST, OPTIONS",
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
