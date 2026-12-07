# Scan Before You Buy

Scan Before You Buy is a native Kotlin and Jetpack Compose app for Android, aimed at the Solana Seeker. It was not generated from a template. Paste a mint, scan a QR code, or pick a coin from CoinGecko. The app reads the mint and market data through a small proxy, then shows a green, yellow, or red report in plain English.

It does not submit transactions, does not ask for a transaction signature, and does not hold or move funds. An optional Mobile Wallet Adapter sign-in only proves a wallet address so the phone can label scans "Scanned by …". History stays on the device.

## Download APK

[Download APK](https://github.com/cocofabio/scan-before-you-buy/releases/tag/v1.0.0)

**Not financial advice.** A green result is not a recommendation to buy. The checks are a snapshot of public data. They do not cover liquidity locks, fake metadata, off-chain promises, or whether a price is fair.

## Screenshots

![Home](docs/screenshots/home.png)

![BONK, yellow report](docs/screenshots/bonk_yellow.png)

![PYUSD, red report](docs/screenshots/pyusd_red.png)

![Sign in with a wallet](docs/screenshots/signin.png)

![Signed-in scan labeled Scanned by](docs/screenshots/scanned_by.png)

## How Coingecko API is used

Search, coin detail, and market data all go through the Cloudflare Worker in `/proxy`. The app never calls CoinGecko itself.

- Search: `GET /v1/search?query=`, forwarded to CoinGecko `/search`.
- Coin detail and market data for a mint: `GET /v1/solana/{mint}`, forwarded to `/coins/solana/contract/{mint}` (price, market cap, 24h volume, tickers, genesis date).
- Mint matching: choosing a search result calls `GET /v1/coins/{id}`, forwarded to `/coins/{id}`. The app reads `platforms.solana` (or `detail_platforms.solana.contract_address` when that field is missing) and continues only when it is a Solana mint.

`COINGECKO_API_KEY` is a Worker secret. It is not in the APK, not in this repo, and not in `local.properties`. The app only knows the proxy base URL.

## How Solana Mobile is used

The Android client uses Mobile Wallet Adapter `clientlib-ktx` 2.1.1 (`com.solanamobile:mobile-wallet-adapter-clientlib-ktx`). It is used only for optional Sign-In With Solana, which labels scans with the wallet address. The app never requests a transaction signature, never builds a transaction, and never sends one.

On-chain reads go through the proxy's allowlisted RPC methods when a proxy URL is set and Settings has no separate RPC override: `getAccountInfo`, `getMultipleAccounts`, `getTokenSupply`, `getTokenLargestAccounts`, and `getEpochInfo`. `SOLANA_RPC_URL` stays a Worker secret and is not returned to the app.

## What it checks

- Mint authority and freeze authority
- Token-2022 extensions: transfer fee, permanent delegate, transfer hook, default state, non-transferable, pausable, and mint close
- Top-10 holder concentration, with pool, vault, and burn accounts excluded

On-chain, via JSON-RPC (`getAccountInfo` with `jsonParsed`, `getTokenSupply`, `getTokenLargestAccounts`):

- Mint authority still set
- Freeze authority still set
- Token-2022 transfer fee, permanent delegate, transfer hook, default frozen state, non-transferable, pausable, and mint close
- Share of supply held by the 10 largest accounts, after pool, vault, and burn accounts that can be identified are left out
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

A classic SPL mint with no Token-2022 extensions gets one "token program" row instead of four empty extension rows. When owner accounts can be resolved, pool, vault, and burn accounts are left out of the top-10 share. Concentration is still a hint, not a list of people. USDC on mainnet is red on purpose: its mint authority is still set, so the check is about control, not reputation.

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
- `POST /v1/rpc` for the allowlisted Solana reads

Coin ids must match `^[a-z0-9](?:[a-z0-9-]{0,98}[a-z0-9])?$`. Mints must be 32-byte base58. The upstream host must be `api.coingecko.com` or `pro-api.coingecko.com`. Redirects are not followed. Each IP gets 30 requests a minute through the Cloudflare rate limiting binding. Requests without `CF-Connecting-IP` are rejected. CORS allows GET, POST, and OPTIONS from any origin so the route can be tried from a browser. The app itself is native and does not depend on CORS.

## Build from source

Requirements: JDK 17 or 21, Android SDK platform 36 (the app still targets 35), build-tools 35.

```bash
cp local.properties.example local.properties
# set sdk.dir, and optionally:
# proxy.base.url=https://<worker>.workers.dev
# Or export PROXY_BASE_URL (see .env.example). Gradle does not load .env itself.
./gradlew assembleDebug test
```

For a local Worker, copy `proxy/.dev.vars.example` to `proxy/.dev.vars` and replace the dummy `COINGECKO_API_KEY` and `SOLANA_RPC_URL`. Do not commit `.dev.vars`.

`PROXY_BASE_URL` is used when `proxy.base.url` is absent. If neither is set, the APK ships with `https://proxy.example.invalid` and market rows say the proxy could not be checked. The URL can also be changed in Settings after install.

When a real proxy URL is set and Settings has no RPC override, chain calls go to `<proxy>/v1/rpc`. Otherwise they use the public mainnet endpoint. Both can be changed in Settings. `siws.domain` (or `SIWS_DOMAIN`) sets the Sign-In With Solana domain. The default is `cocofabio.github.io`. The wallet identity URI is `https://cocofabio.github.io/scan-before-you-buy` and the icon is `icon.png` on that site. `docs/` is what GitHub Pages should publish for that URL.

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Install it with `adb install -r` that path. Android Studio can open `HomePreview` and `ReportPreview` without a device.

Proxy tests:

```bash
cd proxy
npm ci
npm test
npm run typecheck
```

GitHub Actions (`.github/workflows/ci.yml`) runs `./gradlew assembleDebug test`, runs the proxy tests, and uploads the debug APK as an artifact.

The Android client uses `com.solanamobile:mobile-wallet-adapter-clientlib-ktx:2.1.1`. Release builds run R8. UI text uses Figtree, licensed under the SIL Open Font License in `third_party/figtree/OFL.txt`.

## Signed release APK

The keystore stays on your machine. `*.keystore` and `*.jks` are gitignored, and the passwords live only in `local.properties`, which is also gitignored.

```bash
keytool -genkeypair -v -keystore "$HOME/scan-release.keystore" -alias scan \
  -keyalg RSA -keysize 2048 -validity 10000
```

Add these lines to `local.properties` (use the same password for the store and the key; PKCS12 ignores a separate key password):

```
release.store.file=/absolute/path/scan-release.keystore
release.store.password=your-store-password
release.key.alias=scan
release.key.password=your-store-password
```

```bash
./gradlew assembleRelease
```

The signed APK is `app/build/outputs/apk/release/app-release.apk`. Attach it to a GitHub release:

```bash
gh release create v1.0.0 app/build/outputs/apk/release/app-release.apk \
  --title "Scan Before You Buy 1.0.0" \
  --notes "Read-only Solana token scanner for Android."
```

Do not commit the keystore or the passwords.

## Run it on an emulator with Fake Wallet

1. Create an Android emulator image, API 26 or newer. A Google APIs image is fine. The Seeker is a real phone; the emulator is how you try Mobile Wallet Adapter without one.
2. Clone [solana-mobile/mobile-wallet-adapter](https://github.com/solana-mobile/mobile-wallet-adapter) and build the `fakewallet` module's debug APK. Install it on the emulator (`adb install` the APK Gradle prints). Open Fake Wallet once so it can answer `solana-wallet://` intents.
3. Install this app's debug APK.
4. Deploy the proxy (next section) and either rebuild with `proxy.base.url` or paste the worker URL into Settings. With a proxy set and no RPC override, holder lookups go through `<proxy>/v1/rpc`. Public mainnet is only the fallback, and it usually refuses `getTokenLargestAccounts`.
5. On the home screen, tap **Sign in with a wallet**. Fake Wallet opens. Approve the Sign-In With Solana message. The domain is `cocofabio.github.io` unless you changed `siws.domain`. If that wallet build is simulating "sign-in not supported", the Mobile Wallet Adapter client falls back to `signMessage` for the same text. Either way this app stores the address locally and shows **Scanned by** plus a shortened address. It never builds a transaction.
6. Paste `EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v` (USDC) and tap **Check**. The report stays red because the mint authority is still set. An extra row explains that a CoinGecko-listed stablecoin is often issuer-controlled on purpose. That row does not clear the red checks.
7. For the camera, the emulator's virtual scene can show a QR image, or use **Search CoinGecko** and pick a Solana coin. A QR that is not a mint stays on the scanner with a short error.

Sign-out clears the label on the phone. If the process still holds a wallet auth token, sign-out also asks the wallet to deauthorize. That is not a transaction.

## Deploy the proxy

```bash
cd proxy
npm ci
npx wrangler login
npx wrangler secret put COINGECKO_API_KEY
npx wrangler secret put SOLANA_RPC_URL
npx wrangler deploy
```

`COINGECKO_API_KEY` and `SOLANA_RPC_URL` are Worker secrets. Do not put them in `wrangler.toml`, `local.properties`, or the app.

`SOLANA_RPC_URL` is the full https URL of an RPC that allows `getTokenLargestAccounts`, for example a free Helius URL with the key in the query string. The worker forwards only `getAccountInfo`, `getMultipleAccounts`, `getTokenSupply`, `getTokenLargestAccounts`, and `getEpochInfo`. Batches are capped at 4. The URL is never returned to the app.

`wrangler.toml` declares a Cloudflare rate limiting binding named `RATE_LIMITER` (30 requests per 60 seconds per IP). It is not an in-memory map, and requests without `CF-Connecting-IP` are rejected instead of sharing one bucket. Search and coin lookups are cached in the Cache API for 120 seconds. RPC responses are not cached.

Demo keys use the defaults already in `wrangler.toml`:

- `COINGECKO_API_BASE = https://api.coingecko.com/api/v3`
- `COINGECKO_KEY_HEADER = x-cg-demo-api-key`

A Pro key needs both lines pointed at `https://pro-api.coingecko.com/api/v3` and `x-cg-pro-api-key` before deploy. The Worker will not send the key to any other host.

After deploy, Wrangler prints a `*.workers.dev` URL. Put that in `local.properties` as `proxy.base.url` or type it into Settings. Confirm `GET /health` returns `{"ok":true}`.

## Demo video (about 3 minutes)

1. **0:00** Home screen. Say the name, that it is read-only, and that it is not financial advice. Point at the disclaimer.
2. **0:20** Paste the USDC mint and open the report. Read the red mint-authority line, the yellow freeze-authority line, then the issuer-controlled stablecoin note. Say that the note explains a regulated token, and that the red check is still true: the issuer can mint more. Then show supply, holder concentration (pools called out separately when the proxied RPC can see owners), and the CoinGecko price.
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
