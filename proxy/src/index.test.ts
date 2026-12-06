import { afterEach, describe, expect, it, vi } from "vitest";
import { handleRequest, isMint, type Env, type RateLimiter } from "./index";

const USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v";
const KEY = "demo-key-not-real";

function allowAll(): RateLimiter {
  return { async limit() { return { success: true }; } };
}

function env(overrides: Partial<Env> = {}): Env {
  return {
    COINGECKO_API_KEY: KEY,
    COINGECKO_API_BASE: "https://api.coingecko.com/api/v3",
    COINGECKO_KEY_HEADER: "x-cg-demo-api-key",
    SOLANA_RPC_URL: "https://rpc.example/solana?api-key=super-secret-key",
    RATE_LIMITER: allowAll(),
    ...overrides,
  };
}

function request(path: string, init: RequestInit = {}, ip = "203.0.113.10"): Request {
  const headers = new Headers(init.headers);
  headers.set("CF-Connecting-IP", ip);
  return new Request(`https://proxy.test${path}`, { ...init, headers });
}

afterEach(() => {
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

  it("uses the rate-limit binding per IP and never a shared anonymous bucket", async () => {
    const keys: string[] = [];
    const limiter: RateLimiter = {
      async limit({ key }) {
        keys.push(key);
        return { success: key !== "203.0.113.10" || keys.filter((item) => item === key).length <= 1 };
      },
    };
    vi.stubGlobal("fetch", async () => new Response("{}", { status: 200, headers: { "content-type": "application/json" } }));
    const first = await handleRequest(request("/v1/search?query=sol"), env({ RATE_LIMITER: limiter }));
    const second = await handleRequest(request("/v1/search?query=sol"), env({ RATE_LIMITER: limiter }));
    const other = await handleRequest(request("/v1/search?query=sol", {}, "203.0.113.11"), env({ RATE_LIMITER: limiter }));
    expect(first.status).toBe(200);
    expect(second.status).toBe(429);
    expect(other.status).toBe(200);
    expect(keys).not.toContain("anonymous");

    const noIp = new Request("https://proxy.test/v1/search?query=sol");
    const missing = await handleRequest(noIp, env({ RATE_LIMITER: limiter }));
    expect(missing.status).toBe(400);
    expect(await missing.json()).toEqual({ error: "missing_client_ip" });
  });

  it("fails closed when the rate-limit binding is missing", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const response = await handleRequest(request("/v1/search?query=sol"), env({ RATE_LIMITER: undefined }));
    expect(response.status).toBe(503);
    expect(fetchMock).not.toHaveBeenCalled();
  });
});

describe("rpc proxy", () => {
  it("forwards allowlisted methods and hides the upstream secret", async () => {
    const seen: string[] = [];
    vi.stubGlobal("fetch", async (input: string | URL, init?: RequestInit) => {
      seen.push(String(input));
      expect(init?.method).toBe("POST");
      return new Response(JSON.stringify({ jsonrpc: "2.0", result: { value: [] }, id: 1 }), { status: 200 });
    });
    const body = JSON.stringify({
      jsonrpc: "2.0",
      id: 1,
      method: "getTokenLargestAccounts",
      params: [USDC],
    });
    const response = await handleRequest(request("/v1/rpc", { method: "POST", body }), env());
    expect(response.status).toBe(200);
    expect(seen).toEqual(["https://rpc.example/solana?api-key=super-secret-key"]);
    expect(await response.text()).not.toContain("super-secret-key");

    const blocked = await handleRequest(
      request("/v1/rpc", {
        method: "POST",
        body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "getBalance", params: [USDC] }),
      }),
      env(),
    );
    expect(blocked.status).toBe(400);
    expect(seen).toHaveLength(1);
  });

  it("caps batches and accepts getEpochInfo", async () => {
    vi.stubGlobal("fetch", async () => new Response("{}", { status: 200 }));
    const calls = Array.from({ length: 5 }, () => ({
      jsonrpc: "2.0",
      id: 1,
      method: "getEpochInfo",
      params: [],
    }));
    const tooBig = await handleRequest(request("/v1/rpc", { method: "POST", body: JSON.stringify(calls) }), env());
    expect(tooBig.status).toBe(400);
    const epoch = await handleRequest(
      request("/v1/rpc", {
        method: "POST",
        body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "getEpochInfo", params: [] }),
      }),
      env(),
    );
    expect(epoch.status).toBe(200);
  });
});

describe("cache", () => {
  it("caches search responses for a short time", async () => {
    const store = new Map<string, Response>();
    const cache = {
      async match(input: Request) {
        return store.get(input.url)?.clone();
      },
      async put(input: Request, response: Response) {
        store.set(input.url, response.clone());
      },
    };
    vi.stubGlobal("caches", { default: cache });
    let fetches = 0;
    vi.stubGlobal("fetch", async () => {
      fetches += 1;
      return new Response(JSON.stringify({ coins: [{ id: "usd-coin" }] }), {
        status: 200,
        headers: { "content-type": "application/json" },
      });
    });
    const first = await handleRequest(request("/v1/search?query=usd"), env());
    const second = await handleRequest(request("/v1/search?query=usd"), env());
    expect(first.status).toBe(200);
    expect(await second.json()).toEqual({ coins: [{ id: "usd-coin" }] });
    expect(fetches).toBe(1);
    expect(second.headers.get("cache-control")).toContain("max-age=");
  });
});

describe("isMint", () => {
  it("accepts USDC and rejects lookalikes", () => {
    expect(isMint(USDC)).toBe(true);
    expect(isMint("0".repeat(44))).toBe(false);
    expect(isMint(USDC.slice(0, 20))).toBe(false);
  });
});
