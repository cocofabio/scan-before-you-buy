import { afterEach, describe, expect, it, vi } from "vitest";
import { handleRequest, isMint, resetRateLimiterForTests, type Env } from "./index";

const USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v";
const KEY = "demo-key-not-real";

function env(overrides: Partial<Env> = {}): Env {
  return {
    COINGECKO_API_KEY: KEY,
    COINGECKO_API_BASE: "https://api.coingecko.com/api/v3",
    COINGECKO_KEY_HEADER: "x-cg-demo-api-key",
    ...overrides,
  };
}

function request(path: string, init: RequestInit = {}, ip = "203.0.113.10"): Request {
  const headers = new Headers(init.headers);
  headers.set("CF-Connecting-IP", ip);
  return new Request(`https://proxy.test${path}`, { ...init, headers });
}

afterEach(() => {
  resetRateLimiterForTests();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("allowlist", () => {
  it("forwards search and attaches the secret header", async () => {
    const seen: { url: string; header: string | null; redirect?: string }[] = [];
    vi.stubGlobal("fetch", async (input: string | URL, init?: RequestInit) => {
      const url = String(input);
      const headers = new Headers(init?.headers);
      seen.push({ url, header: headers.get("x-cg-demo-api-key"), redirect: init?.redirect });
      return new Response(JSON.stringify({ coins: [] }), {
        status: 200,
        headers: { "content-type": "application/json" },
      });
    });

    const response = await handleRequest(request("/v1/search?query=usd%20coin&evil=1"), env());
    expect(response.status).toBe(200);
    expect(seen).toHaveLength(1);
    expect(seen[0].url).toBe("https://api.coingecko.com/api/v3/search?query=usd%20coin");
    expect(seen[0].header).toBe(KEY);
    expect(seen[0].redirect).toBe("manual");
    const body = await response.text();
    expect(body).not.toContain(KEY);
    expect(response.headers.get("access-control-allow-origin")).toBe("*");
  });

  it("forwards a solana mint and a coin id, and rejects everything else", async () => {
    const urls: string[] = [];
    vi.stubGlobal("fetch", async (input: string | URL) => {
      urls.push(String(input));
      return new Response("{}", { status: 200, headers: { "content-type": "application/json" } });
    });

    expect((await handleRequest(request(`/v1/solana/${USDC}`), env())).status).toBe(200);
    expect(urls[0]).toContain(`/coins/solana/contract/${USDC}?`);
    expect(urls[0]).toContain("market_data=true");

    expect((await handleRequest(request("/v1/coins/usd-coin"), env())).status).toBe(200);
    expect(urls[1]).toContain("/coins/usd-coin?");
    expect(urls[1]).not.toContain("developer_data=true");

    expect((await handleRequest(request("/v1/coins/usd-coin/market_chart"), env())).status).toBe(404);
    expect((await handleRequest(request("/v1/simple/price?ids=bitcoin"), env())).status).toBe(404);
    expect((await handleRequest(request(`/v1/solana/${USDC}/../secret`), env())).status).toBe(400);
    expect(urls).toHaveLength(2);
  });

  it("rejects malformed mints and coin ids before calling upstream", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    expect((await handleRequest(request("/v1/solana/not-a-mint"), env())).status).toBe(400);
    expect((await handleRequest(request("/v1/solana/OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO"), env())).status).toBe(400);
    expect((await handleRequest(request("/v1/coins/USD-COIN"), env())).status).toBe(400);
    expect((await handleRequest(request("/v1/solana/../etc/passwd"), env())).status).toBe(404);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("does not follow redirects or echo the key", async () => {
    vi.stubGlobal("fetch", async () => new Response(null, { status: 302, headers: { location: "https://evil.example" } }));
    const redirected = await handleRequest(request(`/v1/solana/${USDC}`), env());
    expect(redirected.status).toBe(502);
    expect(await redirected.json()).toEqual({ error: "upstream_redirect" });

    vi.stubGlobal("fetch", async () => new Response(JSON.stringify({ leak: KEY }), { status: 200 }));
    const leaked = await handleRequest(request("/v1/search?query=bonk"), env());
    expect(leaked.status).toBe(502);
    expect(await leaked.text()).not.toContain(KEY);
  });
});

describe("guards", () => {
  it("answers CORS preflight and health without the key", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const preflight = await handleRequest(request("/v1/search", { method: "OPTIONS" }), env({ COINGECKO_API_KEY: undefined }));
    expect(preflight.status).toBe(204);
    expect(preflight.headers.get("access-control-allow-methods")).toContain("GET");
    const health = await handleRequest(request("/health"), env({ COINGECKO_API_KEY: undefined }));
    expect(health.status).toBe(200);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("fails closed when the secret or base host is missing", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const missing = await handleRequest(request("/v1/search?query=sol"), env({ COINGECKO_API_KEY: "" }));
    expect(missing.status).toBe(500);
    expect(await missing.json()).toEqual({ error: "proxy_misconfigured" });
    const evil = await handleRequest(
      request("/v1/search?query=sol"),
      env({ COINGECKO_API_BASE: "https://evil.example/api" }),
    );
    expect(evil.status).toBe(500);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("rate limits per IP", async () => {
    vi.stubGlobal(
      "fetch",
      async () => new Response("{}", { status: 200, headers: { "content-type": "application/json" } }),
    );
    for (let i = 0; i < 30; i++) {
      const ok = await handleRequest(request("/v1/search?query=sol"), env());
      expect(ok.status).toBe(200);
    }
    const blocked = await handleRequest(request("/v1/search?query=sol"), env());
    expect(blocked.status).toBe(429);
    expect(await blocked.json()).toEqual({ error: "rate_limited" });

    const other = await handleRequest(request("/v1/search?query=sol", {}, "203.0.113.11"), env());
    expect(other.status).toBe(200);
  });
});

describe("isMint", () => {
  it("accepts USDC and rejects lookalikes", () => {
    expect(isMint(USDC)).toBe(true);
    expect(isMint("0".repeat(44))).toBe(false);
    expect(isMint(USDC.slice(0, 20))).toBe(false);
  });
});
