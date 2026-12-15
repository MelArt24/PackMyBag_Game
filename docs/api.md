# PackMyBag Game - API Reference

This reference covers routes registered in [Routing.kt](../backend/src/main/kotlin/Routing.kt).
Examples describe the current backend. Routes marked for adaptation still
use the simulator model.

## 1. General Conventions

- Production requests use HTTPS.
- Requests with a JSON body use `Content-Type: application/json`.
- JSON field names use camelCase. All fields in the request examples are
  required strings unless stated otherwise.
- Protected endpoints use `Authorization: Bearer <accessToken>`.
- UUIDs are represented as strings. Token lifetimes are expressed in seconds.
- API versioning and the production base URL remain to be defined.
- Never log passwords or raw tokens.

## 2. Endpoint Reference

| Method | Path | Authentication | Status |
|---|---|---|---|
| POST | [`/auth/register`](#41-register) | None | Implemented |
| POST | [`/auth/login`](#42-login) | Credentials in body | Implemented |
| POST | [`/auth/refresh`](#43-refresh-token) | Refresh token in body | Implemented |
| POST | [`/auth/logout`](#44-logout) | Bearer access token | Implemented |
| GET | [`/games/active`](#52-get-active-game) | Bearer access token | Implemented |
| POST | [`/games`](#53-create-game) | Bearer access token | Implemented |
| POST | [`/games/{gameId}/next-day`](#61-next-day) | Bearer access token | Implemented |
| GET | [`/games/{gameId}/result`](#64-game-result) | Bearer access token | Implemented |
| GET | [`/games/{gameId}/ventures`](#16-startup-investments) | Bearer access token | Implemented |
| POST | [`/games/{gameId}/ventures/invest`](#16-startup-investments) | Bearer access token | Implemented |
| GET | [`/games/{gameId}/market`](#62-market) | Bearer access token | Implemented |
| GET | [`/games/{gameId}/market/{assetId}/history`](#63-price-history) | Bearer access token | Implemented |
| POST | [`/trades`](#131-execute-trade) | Bearer access token | Implemented |
| GET | [`/portfolio`](#14-portfolio) | Bearer access token | Implemented |
| GET | [`/portfolio/history`](#14-portfolio) | Bearer access token | Implemented |
| GET | [`/transactions`](#132-list-transactions) | Bearer access token | Implemented |
| GET | [`/profile`](#151-get-profile) | Bearer access token | Implemented |
| GET | [`/achievements`](#152-list-achievements) | Bearer access token | Implemented |
| GET | [`/`](#9-development-endpoints) | None | Development |
| GET | [`/json/kotlinx-serialization`](#9-development-endpoints) | None | Development |

### Game data integration

Game creation uses fixed capital and initializes a separate market.
Profile and achievements expose permanent player progression for the game.
The [GDD](GDD.md) defines the intended behavior.

## 3. Common Request and Response Models

### TokenResponse

Used by Login and Refresh on success (`200 OK`, JSON).

```json
{
  "accessToken": "<signed-JWT>",
  "refreshToken": "<opaque-refresh-token>",
  "tokenType": "Bearer",
  "expiresIn": 900
}
```

| Field | Type | Description |
|---|---|---|
| `accessToken` | String | Signed JWT for protected requests |
| `refreshToken` | String | Opaque, 43-character Base64URL token without padding |
| `tokenType` | String | Always `Bearer` |
| `expiresIn` | Integer (64-bit) | Access token lifetime in seconds, at most 900 |

On refresh, `expiresIn` can be smaller than 900 near absolute session
expiration. Both Login and Refresh set `Cache-Control: no-store`.

See [System Architecture](architecture.md#authentication) for JWT
claims, token lifetimes, security and session management.

### Shared credential validation

- Email is normalized using `trim().lowercase()`, limited to 320 characters
  with a local part of 1–64 characters, and validated against the backend's
  email pattern (ASCII local part and dotted domain).
- Password length is 8–128 Unicode code points. Passwords are not trimmed
  or otherwise normalized.
- JSON deserialization uses kotlinx.serialization; malformed bodies,
  missing required fields or incompatible field types are rejected.

## 4. Authentication

### 4.1 Register

`POST /auth/register`

Creates a user account and its progression record atomically.
No access token, refresh token or investment simulation is created.

Request:

```json
{
  "nickname": "Investor",
  "email": "user@example.com",
  "password": "ExamplePassword123"
}
```

Nickname must contain 2–50 Unicode code points after trimming ordinary
spaces and must not contain U+0000. Email and password follow the shared
credential validation rules.

Success: `201 Created`

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000"
}
```

| Status | Response body |
|---|---|
| 201 | JSON object containing the user UUID as `id` |
| 400 | `{"error":"Invalid registration JSON"}` |
| 400 | `{"error":"Invalid field","field":"nickname"}` (or `email`, `password`) |
| 409 | `{"error":"Email is already registered"}` |
| 415 | No application-defined JSON body |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

### 4.2 Login

`POST /auth/login`

Validates credentials and creates an independent session and its initial
refresh token in a single database transaction. No access token is required
in the request.

Request:

```json
{
  "email": "user@example.com",
  "password": "ExamplePassword123"
}
```

Email and password follow the shared credential validation rules.
Success: `200 OK` with [TokenResponse](#tokenresponse).
Response header: `Cache-Control: no-store`.

| Status | Response body |
|---|---|
| 200 | TokenResponse |
| 400 | `{"error":"Invalid login JSON"}` |
| 400 | `{"error":"Invalid field","field":"email"}` (or `password`) |
| 401 | `{"error":"Invalid credentials"}` |
| 415 | No application-defined JSON body |
| 429 | No application-defined JSON body; `Retry-After: 60` |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

Unknown email and incorrect password produce the same authentication
failure. See [Rate Limiting](#8-rate-limiting).

### 4.3 Refresh Token

`POST /auth/refresh`

Rotates the refresh token and issues a new access token within the existing
session. No access token or Authorization header is required.

Request:

```json
{
  "refreshToken": "<current-refresh-token>"
}
```

The refresh token must match `[A-Za-z0-9_-]{43}` exactly; whitespace
is not trimmed.

Success: `200 OK` with [TokenResponse](#tokenresponse).
Response header: `Cache-Control: no-store`.

| Status | Response body |
|---|---|
| 200 | Replacement TokenResponse |
| 400 | `{"error":"Invalid refresh JSON"}` |
| 400 | `{"error":"Invalid field","field":"refreshToken"}` |
| 401 | `{"error":"Invalid refresh token"}` |
| 415 | No application-defined JSON body |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

Client behavior:

- Securely replace both stored tokens after successful rotation.
- Serialize refresh requests; do not send the same refresh token concurrently.
- Unknown tokens, expired unused tokens, expired or revoked sessions, and
  consumed-token reuse return the same generic 401 response.
- Reuse of a consumed token revokes its still-active session, even if that
  consumed token has expired.
- On 401, discard the invalid token pair and require login again.
- If a refresh response is lost after rotation commits, retrying the old token
  can revoke the session. Reauthentication may be required.

### 4.4 Logout

`POST /auth/logout`

Send `Authorization: Bearer <accessToken>` with an empty request body.
The signed `sid` claim identifies the session and `sub` identifies its owner.

| Status | Result |
|---|---|
| 204 | Empty body. The session was revoked or was already revoked, expired, or absent. |
| 401 | Missing, expired, or invalid access token, or missing or invalid `sid`. Check `WWW-Authenticate` for the Bearer challenge. |
| 500 | Plain text. See [Error Handling](#7-error-handling). |

Logout revokes only the identified session. Its refresh tokens can no longer
be used after revocation commits. Previously issued access tokens remain
valid until expiration. If refresh commits first, logout also invalidates the
replacement refresh token.

After a 204 response, clear the local token pair and discard any late
refresh response for that session. An older access token without `sid`
can still be used on other protected routes until it expires. Refresh with
a valid refresh token to obtain an access token with `sid` before logout.

## 5. Game lifecycle

Both routes take the owner from the access token and require no request
body. Missing, expired or invalid credentials return 401 with a Bearer
challenge. Successful responses and the 404 lookup use `Cache-Control: no-store`.

### 5.1 Game response

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "status": "ACTIVE",
  "currentDay": 1,
  "maxDays": 60,
  "difficulty": "BEGINNER",
  "initialCashUsd": "10000.00",
  "cashBalanceUsd": "10000.00",
  "targetEquityUsd": "20000.00",
  "marketTrend": "BULL"
}
```

Day fields are integers. USD values are decimal strings with two fractional
digits. Difficulty follows the current day (`BEGINNER`, `INVESTOR`, `TRADER`,
`EXPERT`, `SURVIVOR`). The public trend is `BULL`, `SIDEWAYS` or `BEAR`.
The seed, company trends, rates and durations are private.

### 5.2 Get active game

`GET /games/active`

| Status | Response |
|---|---|
| 200 | [Game response](#51-game-response), including when cash is zero |
| 401 | Bearer challenge |
| 404 | `{"error":"Active game not found"}` |

Only the caller's ACTIVE game is visible. Archived games are excluded.

### 5.3 Create game

`POST /games`

| Status | Response |
|---|---|
| 201 | [Game response](#51-game-response) after commit |
| 401 | Bearer challenge |
| 409 | `{"error":"Active game already exists"}` |

The server sets starting capital and initializes a new independent market.
A competing or repeated request cannot overwrite the active game. After
409 or an uncertain outcome, retrieve the active game before retrying.
Only the documented 404 confirms absence. A successful creation includes
`progression` as defined in [Operation awards](#153-operation-awards).
`GET /games/active` returns the current game without the creation award.

## 6. Basic Next Day and market

All three endpoints use the JWT subject. Invalid UUIDs or malformed request
bodies return 400 with `{"error":"INVALID_REQUEST"}`. Missing or invalid
authentication returns 401. Missing and foreign games share a 404 response
(`GAME_NOT_FOUND`, or `HISTORY_NOT_FOUND` for history). Responses use no-store.

### 6.1 Next Day

POST `/games/{gameId}/next-day` accepts JSON with a UUID and an integer day.

```json
{"clientRequestId":"512c1d40-a1f7-4a08-9fc1-1a00895ac91c","expectedDay":12}
```

200 OK returns the saved report, including the
[progression award](#153-operation-awards) for newly processed days.
The completed day determines the difficulty used for resolution.

```json
{
  "gameId":"85c412f8-28ee-4152-a59d-1d0eb5d3db0e",
  "clientRequestId":"512c1d40-a1f7-4a08-9fc1-1a00895ac91c",
  "completedDay":12,
  "currentDay":13,
  "completedDifficulty":"BEGINNER",
  "currentDifficulty":"INVESTOR",
  "difficultyChanged":true,
  "event":{
    "eventType":"SECTOR_CRISIS",
    "targetTicker":null,
    "targetSector":"ENERGY",
    "effectRate":"-0.11250000",
    "cashLossUsd":null
  },
  "marketTrend":"BULL",
  "equityUsd":"10125.50",
  "equityChangeUsd":"-12.20",
  "progression":{
    "newlyUnlockedAchievements":[],
    "gainedXp":0,
    "previousLevel":1,
    "level":1,
    "totalXp":40
  }
}
```

Retry with the same game, request ID and expected day after an uncertain
outcome. Even after later transitions the original report is returned.
Use a new ID for each new day. Conflicts return 409 with an `error` string.

| Code | Meaning |
|---|---|
| REQUEST_ID_REUSED | The same game and request ID were used for a different day. |
| GAME_INACTIVE | The run already ended. |
| STALE_DAY | The expected day differs from the current day. |

New reports include closing `equityUsd` and signed `equityChangeUsd` in USD
with two decimal places. The change compares the completed day with the
immediately preceding snapshot, including Day 0 for Day 1. A missing prior
snapshot in an upgraded game leaves the change unavailable. Legacy reports
can lack both fields. Clients should handle absent or null values.
New reports include `currentDifficulty` for `currentDay` and a boolean
`difficultyChanged`. The stage changes after completing days 12, 24, 36
and 48. Earlier stored reports may omit these fields. A missing or null
`event` means no event was recorded for `completedDay`. A retry returns
the original outcome, even after the game enters another stage.

| eventType | Target | Effect |
|---|---|---|
| ECONOMIC_BOOM, MARKET_CRASH | All active assets | Signed rate |
| SECTOR_BOOM, SECTOR_CRISIS | Active assets in `targetSector` | Signed rate |
| COMPANY_SUCCESS, CORPORATE_SCANDAL | Active `targetTicker` | Signed rate |
| BANKRUPTCY | Active `targetTicker` | `-1.00000000`, permanent zero price |
| UNEXPECTED_EXPENSES | Cash | Actual `cashLossUsd` |

Unused target and effect fields are null. `effectRate` is a decimal string
with eight fractional digits after difficulty scaling. For example,
`-0.11250000` contributes ?11.25% to the daily rate before the combined
price limit. The final price also reflects trends and volatility.
`cashLossUsd` is a nonnegative two-place USD string capped at available
cash, including `"0.00"`. Closing equity includes the event's effects.
No future events, random seeds or hidden trends are returned.
The optional `startupOutcomes` array contains one completed investment
per maturity on completedDay, using the shape in [section 16](#16-startup-investments).
Missing means empty, including for older reports. Payouts are already in
closing equity. When the day ends the run, the report includes a gameResult
object matching the result endpoint, and currentDay equals completedDay.
Earlier reports and active runs may omit gameResult or return null.

### 6.2 Market

GET `/games/{gameId}/market` returns 200 with an array sorted by ticker.
Each entry contains the following fields.

```json
{
  "assetId":"d965127e-dc4e-417e-a794-51dbbb503084",
  "ticker":"ABC","name":"Example","description":"Example company",
  "sector":"TECHNOLOGY","riskLevel":"HIGH","status":"ACTIVE",
  "priceUsd":"101.00","changeUsd":"1.00","changePct":"1.00"
}
```

Status is ACTIVE or BANKRUPT. Changes compare the latest price with the
preceding history point. Both changes start at zero. The percentage uses
percentage points rounded half up to two places and is null for a zero
reference price. USD values are decimal strings.

### 6.3 Price history

GET `/games/{gameId}/market/{assetId}/history` returns 200 with all points
in ascending game day order, starting with the Day 0 opening price.
Missing assets return 404 with `HISTORY_NOT_FOUND`.

```json
[{"day":0,"priceUsd":"100.00"},{"day":1,"priceUsd":"101.00"}]
```

### 6.4 Game result

GET /games/{gameId}/result returns 200 for a completed run owned by the
authenticated user. Responses use Cache-Control: no-store.

~~~json
{
  "status": "WON",
  "initialCapitalUsd": "10000.00",
  "finalEquityUsd": "20000.00",
  "targetEquityUsd": "20000.00",
  "totalPnlUsd": "10000.00",
  "returnPercent": "100.00",
  "completedDays": 60,
  "tradeCount": 24,
  "completionXp": 100
}
~~~

Status is WON or LOST. USD values and the signed return percentage are
decimal strings with two fractional digits. Total P&L is final equity
minus initial capital. Return is 100 times total P&L divided by initial
capital. Completed days count saved day resolutions. A trade that triggers
defeat counts toward tradeCount and the open day remains incomplete.
`completionXp` is the persisted run bonus of 100 for victory, 30 for
defeat when closing Day 60, and 0 for early defeat. A defeat during an
open Day 60 counts as early defeat. Achievement rewards appear in the
triggering operation's [progression award](#153-operation-awards). Archived
results from before progression retain their recorded bonus.

Malformed UUIDs return 400 INVALID_REQUEST. Authentication failures return
401. Missing and foreign games return 404 GAME_NOT_FOUND. An owned active
game returns 409 GAME_ACTIVE.

## 7. Error Handling

The current API does not use a universal error envelope.

- Malformed JSON and invalid fields return JSON with an `error` string
  and, for field validation failures, a `field` string.
- Login and refresh credential failures and duplicate email errors return
  JSON with an `error` string. Logout authentication failures return a
  Bearer challenge.
- Game absence and active-run conflicts return JSON with
  an `error` string; authentication failures use a Bearer challenge.
- 415 and 429 do not define a JSON error model; clients must handle the
  HTTP status without relying on a body.
- Unhandled failures return `500 Internal Server Error` with the plain-text
  body `500: Internal server error`.

Clients should handle unexpected response bodies and transport failures
without assuming that every error is JSON.

## 8. Rate Limiting

The current Login rate limiter is in-memory, synchronized and instance-local.

| Parameter | Current behavior |
|---|---|
| Endpoint | `POST /auth/login` |
| Limit | 10 requests per connection peer address |
| Window | Fixed, shared 60-second window |
| Address source | Connection peer address (not forwarded client IP) |
| Capacity | Up to 10,000 distinct addresses per window |
| Rejected requests | `429 Too Many Requests`, `Retry-After: 60` |

All Login requests count before content-type or credential validation.
Once address capacity is reached, requests from new addresses are rejected
until the window resets. Clients behind a shared proxy may share a limit.
Limits are not shared between backend instances; distributed rate limiting
and trusted proxy handling are future decisions. Register and Refresh
currently have no dedicated rate limiter.

## 9. Development Endpoints

These unauthenticated Ktor Generator routes are temporary and are not
production health checks.

| Method | Path | Success response (200 OK) |
|---|---|---|
| GET | `/` | Plain text: `Hello, World!` |
| GET | `/json/kotlinx-serialization` | JSON: `{"hello":"world"}` |

## 10. Related Documentation

- [Game Design Document](GDD.md)
- [System Architecture](architecture.md)
- [Database Design](database.md)
- [Backend setup and tests](../backend/README.md)

## 13. Trading and Transaction History

### 13.1 Execute Trade

`POST /trades` requires a Bearer access token and exactly these JSON fields.

```json
{
  "clientRequestId": "33333333-3333-4333-8333-333333333333",
  "simulationId": "11111111-1111-4111-8111-111111111111",
  "assetId": "44444444-4444-4444-8444-444444444444",
  "side": "SELL",
  "quantity": "0.125",
  "expectedDay": 3
}
```

IDs are UUID strings. Use the game ID as `simulationId`. Supply `BUY` or
`SELL`, an integer day from 1 through 60 and a positive unsigned decimal
string fitting NUMERIC(28,6). Extra trailing zeros are accepted. The server
uses the active asset price in this run. Gross is rounded to cents before
the $1 BUY minimum and the 0.25% fee on either side. Only full liquidation
may round to zero gross. Positive sales below $1 are allowed.

201 returns the execution shown in section 13.2 without ticker or name,
plus the [progression award](#153-operation-awards).
`gameDay` is the accepted day. `realizedPnlUsd` is null for BUY and signed
net proceeds minus sold cost basis for SELL. A matching retry returns
200 with the same record even after day advancement or completion.
Both successes use `Cache-Control: no-store`. Request IDs are scoped to
a simulation. Asset, side, numeric quantity and expected day must match.

Validation errors contain `error` and `code` strings.

| Status | Codes or response |
|---|---|
| 400 | `INVALID_REQUEST`, `INVALID_QUANTITY`, `UNSUPPORTED_PRECISION` |
| 401 | Bearer challenge |
| 404 | `SIMULATION_NOT_FOUND` (including another owner), `ASSET_NOT_FOUND` |
| 409 | `SIMULATION_INACTIVE`, `STALE_DAY`, `IDEMPOTENCY_CONFLICT` |
| 422 | `ASSET_BANKRUPT`, `MINIMUM_BUY_AMOUNT`, `ZERO_GROSS_AMOUNT`, `INSUFFICIENT_CASH`, `INSUFFICIENT_HOLDINGS`, `NUMERIC_OVERFLOW` |
| 500 | Standard server error response |

### 13.2 List Transactions

The endpoint uses a Bearer access token and has no request body. The
backend selects the active simulation by default. Pass `simulationId` for a
specific owned game, including archived games. See [game selection](#14-portfolio). The 200 and 404 responses
use `Cache-Control: no-store`.

| Status | Response |
|---|---|
| 200 | The endpoint's JSON response below |
| 401 | Bearer challenge for a missing, invalid, or expired token |
| 400 | Invalid pagination or simulation ID |
| 404 | `{"error":"Active simulation not found"}` or `{"error":"Simulation not found"}` for explicit IDs |
| 500 | Standard server error response |

Quantity, unit price and USD amounts are decimal strings with 6, 2
and 2 fractional digits respectively. IDs are UUID strings. Execution
timestamps use UTC ISO 8601.

`GET /transactions` is implemented.

`GET /transactions?limit=20&offset=0` returns an object with `simulationId`,
integer `limit` and `offset`, and a `transactions` array. Each item contains
the stored execution fields
(`transactionId`, `clientRequestId`, `simulationId`, `assetId`, `side`,
`quantity`, `unitPriceUsd`, `grossAmountUsd`, `feeUsd`, `gameDay`, `realizedPnlUsd`, `executedAt`) and
the associated catalog `ticker` and `name`. Metadata is current catalog
data. Trades remain visible after an asset becomes inactive or a position is
fully sold.

The default limit is 20 and the accepted range is 1–100. The default
offset is 0 and the accepted range is 0–2147483647. Query values must be
single unsigned decimal integers within their ranges. Invalid pagination
returns 400 with `{"error":"Invalid pagination","code":"INVALID_PAGINATION"}`.
Rows are ordered by `game_day DESC, executed_at DESC, id DESC` before applying the offset
and limit. An offset past the end returns an empty array. Each response
reflects one database snapshot. New trades can shift later pages between
requests, and large offsets can be slower because PostgreSQL skips rows
before returning the page.

```json
{
  "simulationId": "11111111-1111-4111-8111-111111111111",
  "limit": 20,
  "offset": 0,
  "transactions": [
    {
      "transactionId": "22222222-2222-4222-8222-222222222222",
      "clientRequestId": "33333333-3333-4333-8333-333333333333",
      "simulationId": "11111111-1111-4111-8111-111111111111",
      "assetId": "44444444-4444-4444-8444-444444444444",
      "ticker": "AAPL",
      "name": "Apple Inc.",
      "side": "SELL",
      "quantity": "0.125000",
      "unitPriceUsd": "200.00",
      "grossAmountUsd": "25.00",
      "feeUsd": "0.06",
      "gameDay": 3,
      "realizedPnlUsd": "12.44",
      "executedAt": "2026-12-04T15:00:00.123456Z"
    }
  ]
}
```

#### Postman verification

1. Sign in via `POST /auth/login`, set the returned access token as the
   Bearer token, and send `GET {{baseUrl}}/transactions`. With an active
   simulation, expect 200, `Cache-Control: no-store`, and pagination `20/0`.
2. Send `?limit=1&offset=0` and `?limit=1&offset=1` to inspect consecutive
   entries. Use an offset beyond the history to check for an empty array.
3. Send `?limit=1&limit=2` and expect 400 with `INVALID_PAGINATION`.
   Remove the token and expect 401. Use a token from an account without
   an active simulation and expect 404 with `Cache-Control: no-store`.

With seeded data, verify that only the authenticated user's selected run
appears, including fully sold positions and inactive assets. Check ordering
by descending transaction ID for equal days and timestamps.

## 14. Portfolio

`GET /portfolio`, `GET /portfolio/history` and `GET /transactions` require
a Bearer access token. Omit `simulationId` to select the active game or
supply one canonical UUID for an owned active or archived game. Empty,
malformed or repeated IDs return 400 with
`{"error":"Invalid simulationId","code":"INVALID_SIMULATION_ID"}`.
Missing or invalid credentials return 401. No active game returns 404
with `{"error":"Active simulation not found"}`. Unknown and foreign IDs both
return 404 with `{"error":"Simulation not found"}`. Responses with status
200 or 404 use `Cache-Control: no-store`.

### Current portfolio

`GET /portfolio` returns 200 with the following shape for a cash-only game.

```json
{
  "simulationId": "11111111-1111-4111-8111-111111111111",
  "currentDay": 1,
  "initialCashUsd": "10000.00",
  "cashBalanceUsd": "10000.00",
  "holdingsValueUsd": "0.00",
  "costBasisUsd": "0.00",
  "unrealizedPnlUsd": "0.00",
  "realizedPnlUsd": "0.00",
  "lockedCapitalUsd": "0.00",
  "equityUsd": "10000.00",
  "totalPnlUsd": "0.00",
  "totalPnlPct": "0.00",
  "holdings": []
}
```

Holdings are sorted by ticker. Each has `assetId`, `ticker`, `name`, `status`
(ACTIVE or BANKRUPT), `quantity` (6 decimals), `averageCostUsd` (8 decimals),
`costBasisUsd`, `currentPriceUsd`, `marketValueUsd`, `unrealizedPnlUsd` and
`unrealizedPnlPct` (null for zero basis). Other monetary amounts and
percentages are decimal strings with two places. Bankrupt positions keep
their quantity and cost with a zero price. Realized P&L includes all sales
in the selected game, including closed positions. Equity sums cash,
holdings value and active startup principal. Total P&L and percentage
return use initial cash as the baseline.

### Portfolio history

`GET /portfolio/history?simulationId=11111111-1111-4111-8111-111111111111`
returns 200 with `simulationId` and a `points` array in ascending `gameDay`
order. Each point has integer `gameDay` and two-place USD strings
`cashBalanceUsd`, `holdingsValueUsd`, `lockedCapitalUsd` and `equityUsd`.
Day 0 records opening cash. Later points represent completed days only.
Trades never rewrite a point. Missing days in upgraded games remain gaps.

## 15. Profile and Progression

Both routes require a valid Bearer access token and
derive the account from its authenticated identity. A request cannot act for
another account. Responses use `Cache-Control: no-store`, including errors.
Successful responses are JSON, with camelCase fields, JSON numbers for XP,
levels and counts, booleans for status, string UUIDs, and UTC ISO-8601
timestamps. Timestamps may include fractional seconds.

### 15.1 Get Profile

`GET /profile` returns the account's stored lifetime XP, calculated level
and game achievement counts with `200 OK`. It works for accounts without
an active game.

```json
{
  "userId": "1ecfe9ba-4b67-4759-b86b-30a7af359a71",
  "nickname": "Investor",
  "email": "investor@example.com",
  "createdAt": "2026-12-01T09:00:00Z",
  "totalXp": 20,
  "level": 1,
  "currentLevelMinXp": 0,
  "nextLevelMinXp": 100,
  "xpIntoLevel": 20,
  "xpToNextLevel": 80,
  "xpRequiredForLevel": 100,
  "levelProgress": 0.2,
  "unlockedAchievements": 1,
  "totalAchievements": 10
}
```

`xpIntoLevel` is total XP minus the current level minimum. `xpToNextLevel` is
the next level minimum minus total XP. `xpRequiredForLevel` is the difference
between the two level minimums. `levelProgress` is the fraction
`xpIntoLevel / xpRequiredForLevel` in the half-open interval [0, 1).
Achievement counts use the same visibility rule as the catalog. Level `L`
starts at `50 × L × (L - 1)` XP, beginning with level 1 at 0 XP.

### 15.2 List Achievements

`GET /achievements` returns the game catalog and the account's stored
unlock timestamps with `200 OK`. Items are sorted by code. Both progression
reads are read-only. The server awards XP and achievements on game actions.

```json
{
  "achievements": [
    {
      "code": "NEW_BEGINNING",
      "name": "New Beginning",
      "description": "Start your first game.",
      "xpReward": 20,
      "iconKey": "achievement_account_opened",
      "unlockedColor": null,
      "isUnlocked": false,
      "unlockedAt": null
    }
  ]
}
```

The catalog contains the ten GDD game achievement codes, filtered to
active definitions and previously unlocked game achievements. Inactive locked achievements are omitted. A locked item has an
explicit JSON null in `unlockedAt`. `unlockedColor` is a `#RRGGBB` string or
an explicit null if the catalog omits a color.

### 15.3 Operation awards

Successful game creation, trade execution, startup investment and Next Day
return a `progression` object. The award is committed with the action.

| Field | Meaning |
|---|---|
| `newlyUnlockedAchievements` | Achievements unlocked by this action, sorted by code. Each includes `code`, `name`, `description`, `xpReward`, `iconKey`, nullable `unlockedColor` and UTC `unlockedAt`. |
| `gainedXp` | Sum of new achievement XP and any completion bonus. |
| `previousLevel`, `level` | Account level immediately before and after the award. |
| `totalXp` | Lifetime XP immediately after the action. |

An action with no awards returns an empty list, zero gained XP and matching
levels. Replayed trades, investments and Daily Reports return their original
progression object, including its original totals. Records created before
progression omit the object. Trader and Survivor appear in the reports
entering Days 25 and 49, respectively. Each achievement unlocks once per
account.

## 16. Startup investments

Both routes require a bearer token and a game UUID. Responses use
`Cache-Control: no-store`. Unknown games and other owners' games return
404 `GAME_NOT_FOUND`. A missing or invalid token returns 401.

### GET /games/{gameId}/ventures

200 returns the following fields scoped to this run, including archived history.

- `currentDay` (integer) and `cashBalanceUsd` (decimal string).
- `categories` includes ESTABLISHED, GROWTH and MOONSHOT. Each has
  `category`, `firstDay`, `durationDays`, `success`, `partialLoss` and `failure`.
  Each outcome contains decimal strings `probability` (fraction) and
  `payoutMultiplier` (total return including principal).
- `offer` is null for archived runs, used offers and days without an eligible
  offer. Otherwise it contains `offerId` (UUID), `templateCode`, `name`,
  `sector`, `category`, `availableFromDay`, `availableUntilDay` and
  `lastInvestmentDay`. The three-day window is inclusive. The last eligible
  investment day may be earlier to allow maturity by Day 60. Check cash and
  the active limit separately.
- `active` contains receipts in offer order. `completed` contains objects
  with `investment` (receipt), `outcome` (SUCCESS, PARTIAL_LOSS or FAILURE)
  and `payoutUsd` (two-decimal string), also in offer order.

### POST /games/{gameId}/ventures/invest

Send a JSON object with exactly these fields.

```json
{
  "clientRequestId": "fe428e34-ea0d-4fec-9c8b-b8ee486fc883",
  "offerId": "567aaec6-2619-47d5-9b50-5965f597fa4a",
  "expectedDay": 13,
  "amountUsd": "250.00"
}
```

Use canonical UUIDs, an integer day from 1 through 60 and a plain USD
string with 1?4 integer digits and up to two fractional digits ($100?3000).
200 returns an immutable receipt with `investmentId`, `clientRequestId`,
`offerId`, `templateCode`, `name`, `category`, `investedDay`, `maturityDay`
and `amountUsd` (two decimals), plus the
[progression award](#153-operation-awards). Retrying the same normalized order within
the game returns that receipt even after settlement or archival. No fee or
early withdrawal. Each offer accepts one investment. At most three can be active.

Game errors use `{"error":"CODE"}`.

| Status | Codes |
|---|---|
| 400 | INVALID_REQUEST, INVALID_AMOUNT |
| 409 | REQUEST_ID_REUSED, GAME_INACTIVE, STALE_DAY, OFFER_UNAVAILABLE (including used, foreign or too late) |
| 422 | INSUFFICIENT_CASH, INVESTMENT_LIMIT |

Day 60 maturities settle before the final equity check. Investments due
after early defeat remain in the archive with their existing state.
