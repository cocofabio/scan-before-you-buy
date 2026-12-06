# Scan Before You Buy

Scan Before You Buy is a read-only Solana token check for Android, aimed at the Solana Seeker. Paste a mint, scan a QR code, or pick a coin from CoinGecko. The app reads the mint from an RPC endpoint and market data from a small proxy, then shows a green, yellow, or red report in plain English.

It does not submit transactions, does not ask for a transaction signature, and does not hold or move funds. An optional Mobile Wallet Adapter sign-in only proves a wallet address so the phone can label scans "Scanned by …". History stays on the device.

**Not financial advice.** A green result is not a recommendation to buy. The checks are a snapshot of public data. They do not cover liquidity locks, fake metadata, off-chain promises, or whether a price is fair.

## What it checks

On-chain, via JSON-RPC (`getAccountInfo` with `jsonParsed`, `getTokenSupply`, `getTokenLargestAccounts`):

- Mint authority still set
- Freeze authority still set
- Token-2022 transfer fee, permanent delegate, transfer hook, and default frozen state
- Share of supply held by the 10 largest accounts
- Decimals and supply

From CoinGecko, only through the proxy in `/proxy`:

- Whether the mint is listed
- Last price, market cap, and 24h volume
- A short liquidity hint from those figures and the returned ticker count
- Genesis date, when CoinGecko publishes one
- HTTPS links from the coin profile

The RPC endpoint is configurable. It defaults to `https://api.mainnet-beta.solana.com`. The app knows the proxy base URL and nothing else about CoinGecko. There is no API key, keystore, or analytics in the repo or the APK.

## Verdicts

| Light | When |
| --- | --- |
| Red | Any high-risk finding. Examples: mint authority still set, permanent delegate set, transfer fee of 10% or more, new accounts frozen by default, top 10 accounts hold 70% or more of supply. |
| Yellow | No high-risk finding, but something is uncomfortable or missing. Examples: freeze authority still set, transfer fee under 10% or a fee that can be turned on later, transfer hook program set, top 10 hold 40% or more, mint not listed, market data unavailable, 24h volume under $5,000, market cap under $25,000, genesis date under 30 days. |
| Green | None of the above. Info rows (price, a normal supply, an unknown genesis date) do not change the color. |

A classic SPL mint with no Token-2022 extensions gets one "token program" row instead of four empty extension rows. Pools and program accounts count as holders, so concentration is a hint, not a list of people. USDC on mainnet is red on purpose: its mint authority is still set, so the check is about control, not reputation.

## Architecture

```
Seeker / emulator
  Compose UI
    |-- Solana JSON-RPC          configurable, default public mainnet-beta
    |-- Cloudflare Worker        /proxy  (CoinGecko key stays here)
    |-- Room                     local scan history
    |-- DataStore                RPC URL, proxy URL, wallet label
    |-- Mobile Wallet Adapter    Sign-In With Solana, or signMessage if the wallet has no SIWS
```

The risk score and the JSON parsers are plain Kotlin. Unit tests load recorded fixtures and do not open a socket, except the client tests, which talk to OkHttp's MockWebServer on localhost.

`/proxy` is a TypeScript Cloudflare Worker. It forwards only:

- `GET /v1/search?query=`
- `GET /v1/coins/:id`
- `GET /v1/solana/:mint`

Coin ids must match `^[a-z0-9](?:[a-z0-9-]{0,98}[a-z0-9])?$`. Mints must be 32-byte base58. The upstream host must be `api.coingecko.com` or `pro-api.coingecko.com`. Redirects are not followed. Each IP gets 30 requests a minute, counted in the Worker isolate (a basic burst limit, not a global quota). CORS allows GET and OPTIONS from any origin so the route can be tried from a browser. The app itself is native and does not depend on CORS.

## Build

Requirements: JDK 17 or 21, Android SDK platform 36 (the app still targets 35), build-tools 35.

```bash
cp local.properties.example local.properties
# set sdk.dir, and optionally:
# proxy.base.url=https://<worker>.workers.dev
./gradlew assembleDebug test
```

`PROXY_BASE_URL` is used when `proxy.base.url` is absent. If neither is set, the APK ships with `https://proxy.example.invalid` and market rows say the proxy could not be checked. The URL can also be changed in Settings after install.

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Install it with `adb install -r` that path. Android Studio can open `HomePreview` and `ReportPreview` without a device.

Proxy tests:

```bash
cd proxy
npm ci
npm test
npm run typecheck
```

GitHub Actions (`.github/workflows/ci.yml`) runs `./gradlew assembleDebug test`, runs the proxy tests, and uploads the debug APK as an artifact.

The Android client uses `com.solanamobile:mobile-wallet-adapter-clientlib-ktx:2.1.1`. That release still speaks Sign-In With Solana and compiles against SDK 35. UI text uses Figtree, licensed under the SIL Open Font License in `third_party/figtree/OFL.txt`.

## Run it on an emulator with Fake Wallet

1. Create an Android emulator image, API 26 or newer. A Google APIs image is fine. The Seeker is a real phone; the emulator is how you try Mobile Wallet Adapter without one.
2. Clone [solana-mobile/mobile-wallet-adapter](https://github.com/solana-mobile/mobile-wallet-adapter) and build the `fakewallet` module's debug APK. Install it on the emulator (`adb install` the APK Gradle prints). Open Fake Wallet once so it can answer `solana-wallet://` intents.
3. Install this app's debug APK. Leave the RPC on public mainnet-beta unless you have another HTTPS endpoint.
4. Deploy the proxy (next section) and either rebuild with `proxy.base.url` or paste the worker URL into Settings.
5. On the home screen, tap **Sign in with a wallet**. Fake Wallet opens. Approve the Sign-In With Solana message. If that wallet build is simulating "sign-in not supported", the Mobile Wallet Adapter client falls back to `signMessage` for the same text. Either way this app stores the address locally and shows **Scanned by** plus a shortened address. It never builds a transaction.
6. Paste `EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v` (USDC) and tap **Check**. You should get a red report because the mint authority is still set.
7. For the camera, the emulator's virtual scene can show a QR image, or use **Search CoinGecko** and pick a Solana coin. A QR that is not a mint stays on the scanner with a short error.

Sign-out clears the label on the phone. If the process still holds a wallet auth token, sign-out also asks the wallet to deauthorize. That is not a transaction.

## Deploy the proxy

```bash
cd proxy
npm ci
npx wrangler login
npx wrangler secret put COINGECKO_API_KEY
npx wrangler deploy
```

`COINGECKO_API_KEY` is a Worker secret. Do not put it in `wrangler.toml`, `local.properties`, or the app.

Demo keys use the defaults already in `wrangler.toml`:

- `COINGECKO_API_BASE = https://api.coingecko.com/api/v3`
- `COINGECKO_KEY_HEADER = x-cg-demo-api-key`

A Pro key needs both lines pointed at `https://pro-api.coingecko.com/api/v3` and `x-cg-pro-api-key` before deploy. The Worker will not send the key to any other host.

After deploy, Wrangler prints a `*.workers.dev` URL. Put that in `local.properties` as `proxy.base.url` or type it into Settings. Confirm `GET /health` returns `{"ok":true}`.

## Demo video (about 3 minutes)

1. **0:00** Home screen. Say the name, that it is read-only, and that it is not financial advice. Point at the disclaimer.
2. **0:20** Paste the USDC mint and open the report. Read the red mint-authority line, the yellow freeze-authority line, then supply, decimals, and the CoinGecko price and volume. Say that a familiar asset can still be red because the check is about who can mint or freeze, not about brand.
3. **1:15** Back out. Search "USDC", pick the Solana coin, and show that it lands on the same mint.
4. **1:40** Scan a QR of a mint (or show the camera permission and a failed non-mint QR, then paste). Keep this short.
5. **2:05** Settings. Show the RPC default and the proxy URL. Tap Sign in. Fake Wallet approves the message. Return to a "Scanned by" chip. Open scan history and show the USDC row stored on the phone.
6. **2:40** Sign out. End on the disclaimer: no transaction was requested, and the CoinGecko key never ships in the app.

## Project layout

```
app/            Kotlin, Jetpack Compose, Room, DataStore, CameraX, Mobile Wallet Adapter
proxy/          Cloudflare Worker and vitest
.github/        CI: debug APK, unit tests, proxy tests
```
