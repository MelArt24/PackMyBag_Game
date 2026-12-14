# PackMyBag - API Reference

This document is the source of truth for HTTP endpoints and client-facing
contracts. Implemented endpoints describe the current backend behavior;
planned endpoints are not available until implemented.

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
| GET | [`/simulations/active`](#52-get-active-simulation) | Bearer access token | Implemented |
| POST | [`/simulations`](#53-create-simulation) | Bearer access token | Implemented |
| GET | [`/transactions`](#132-list-transactions) | Bearer access token | Implemented |
| GET | [`/profile`](#151-get-profile) | Bearer access token | Implemented |
| GET | [`/achievements`](#152-list-achievements) | Bearer access token | Implemented |
| GET | [`/`](#9-development-endpoints) | None | Development |
| GET | [`/json/kotlinx-serialization`](#9-development-endpoints) | None | Development |

### Game data integration

The game market catalog, price history, trading, and portfolio valuation
endpoints are currently unavailable. Their REST contracts will be documented
when the game data integration is implemented.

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

See [System Architecture](architecture.md#41-authentication) for JWT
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

## 5. Simulation Initialization

Both endpoints require a valid Bearer access token. The server derives the
owner from the validated JWT `sub` claim, never from a client-supplied user ID.
An active simulation is a row in `simulation_runs` with `ended_at IS NULL`,
regardless of its cash balance.

### 5.1 SimulationResponse

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440001",
  "initialCashUsd": "1000.00",
  "cashBalanceUsd": "1000.00",
  "startedAt": "2026-12-03T08:00:00Z"
}
```

| Field | Type | Description |
|---|---|---|
| `id` | String (UUID) | Simulation identifier |
| `initialCashUsd` | String (decimal) | Original starting balance in USD |
| `cashBalanceUsd` | String (decimal) | Current available cash in USD |
| `startedAt` | String (ISO 8601 UTC) | Creation timestamp |

Money is represented as decimal strings with exactly two fractional digits
in responses. Use exact decimal arithmetic (BigDecimal), not floating point.

### 5.2 Get Active Simulation

`GET /simulations/active`

No request body. Returns only the authenticated user's active simulation.

| Status | Response body |
|---|---|
| 200 | [SimulationResponse](#51-simulationresponse) |
| 404 | `{"error":"Active simulation not found"}` |
| 401 | Bearer challenge for missing or invalid access token |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

An active simulation with zero cash still returns 200. Archived simulations
are not returned. Successful responses and the simulation-not-found
response use `Cache-Control: no-store`.

### 5.3 Create Simulation

`POST /simulations`

Request (`Content-Type: application/json`):

```json
{
  "initialCashUsd": "1000.00"
}
```

The required string must match `[0-9]+(\.[0-9]{1,2})?` in full and represent
a value between 100 and 20000 USD inclusive. Reject whitespace, signs,
exponents, more than two fractional digits, and out-of-range values;
do not round invalid input.

After authentication and validation, create a simulation atomically with
the authenticated user's ID, both cash fields equal to the selected amount,
a server-generated ID and creation timestamp, and NULL end time and final
value. Do not modify any existing simulation, progression, holdings,
transactions or snapshots.

Enforce the one-active-simulation invariant using the existing partial
unique index `ux_sim_one_active_per_user`. Concurrent or repeated valid
creation requests while an active simulation exists must not create a
second run or change its balance. Map only the active-simulation uniqueness
conflict to 409; unexpected database failures remain server errors.
Archived runs alone do not prevent creation.

| Status | Response body |
|---|---|
| 201 | [SimulationResponse](#51-simulationresponse) |
| 400 | `{"error":"Invalid simulation JSON"}` for malformed or missing/wrong-type required fields |
| 400 | `{"error":"Invalid field","field":"initialCashUsd"}` for invalid amount strings |
| 401 | Bearer challenge for missing or invalid access token |
| 409 | `{"error":"Active simulation already exists"}` |
| 415 | No application-defined JSON body |
| 500 | Plain text; see [Error Handling](#7-error-handling) |

Successful creation responses use `Cache-Control: no-store`.

### 5.4 Client Initialization Flow

- After login or successful session restoration, request the active
  simulation. On 200, open the authenticated home flow; on the documented
  404 response, open the account profile. Game creation UI is pending.
- On 201 from creation, open the home flow using the returned simulation.
- On 409 or an uncertain creation outcome (e.g. lost response), retrieve
  the active simulation again before retrying creation.
- Treat authentication failures through the existing authentication flow.
  Transport failures, unexpected responses and server errors must not
  be interpreted as absence of a simulation.
- Simulation reset is a separate, planned operation; creation never
  archives or replaces an existing active run.

## 7. Error Handling

The current API does not use a universal error envelope.

- Malformed JSON and invalid fields return JSON with an `error` string
  and, for field validation failures, a `field` string.
- Login and refresh credential failures and duplicate email errors return
  JSON with an `error` string. Logout authentication failures return a
  Bearer challenge.
- Simulation absence and active-run conflicts return JSON with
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

- [Project Overview](overview.md)
- [System Architecture](architecture.md)
- [Database Design](database.md)
- [Backend setup and tests](../backend/README.md)

## 13. Transaction History

The endpoint uses a Bearer access token and has no request body. The
backend selects the active simulation for the user identified by the token.
Archived simulations are outside this contract. The 200 and 404 responses
use `Cache-Control: no-store`.

| Status | Response |
|---|---|
| 200 | The endpoint's JSON response below |
| 401 | Bearer challenge for a missing, invalid, or expired token |
| 404 | `{"error":"Active simulation not found"}` |
| 500 | Standard server error response |

Financial values are plain decimal strings. Quantity uses 12 fractional digits,
unit prices and average cost use 10, and USD amounts and percentages use 2.
IDs are UUID strings and timestamps are UTC ISO 8601 strings. Nullable fields
are present with JSON `null` when their value is unavailable.

### 13.2 List Transactions

`GET /transactions` is implemented.

`GET /transactions?limit=20&offset=0` returns an object with `simulationId`,
integer `limit` and `offset`, and a `transactions` array. Each item contains
the immutable execution fields from [Execute Trade](#12-execute-trade)
(`transactionId`, `clientRequestId`, `simulationId`, `assetId`, `side`,
`quantity`, `unitPriceUsd`, `grossAmountUsd`, `feeUsd`, `executedAt`) and
the associated catalog `ticker` and `name`. Metadata is current catalog
data. Trades remain visible after an asset becomes inactive or a position is
fully sold.

The default limit is 20 and the accepted range is 1–100. The default
offset is 0 and the accepted range is 0–2147483647. Query values must be
single unsigned decimal integers within their ranges. Invalid pagination
returns 400 with `{"error":"Invalid pagination","code":"INVALID_PAGINATION"}`.
Rows are ordered by `executed_at DESC, id DESC` before applying the offset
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
      "quantity": "0.125000000000",
      "unitPriceUsd": "200.0000000000",
      "grossAmountUsd": "25.00",
      "feeUsd": "0.00",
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

#### PostgreSQL verification

Use a disposable PostgreSQL database initialized with the project schema.
Prepare two users with active simulations and a third without one. For
the first user, seed a matching BUY and full SELL without a holdings row,
set the asset inactive in the catalog, and give both trades the same
`executed_at` but different transaction IDs. Give the second user's active
simulation and the first user's archived simulation one trade each.
Compare the first user's API response against this reference query in
psql, after setting `user_id` to the first user's UUID.

```sql
SELECT t.*, a.ticker, a.name
FROM simulation_runs s
JOIN transactions t ON t.simulation_id = s.id
JOIN assets a ON a.id = t.asset_id
WHERE s.user_id = :'user_id'::uuid AND s.ended_at IS NULL
ORDER BY t.executed_at DESC, t.id DESC;
```

Confirm both trades for the inactive asset appear in descending UUID
order, with their stored amounts and no entries from other simulations.
Check that `limit=1` with offsets 0, 1, and 2 returns the first trade,
the second trade, and an empty array respectively. Sign in as the second
user and verify that only their trade appears. Check 404 for the third
user, then create an empty active simulation and check for 200 with an
empty array.

## 15. Profile and Progression

Both routes require a valid Bearer access token and
derive the account from its authenticated identity. A request cannot act for
another account. Responses use `Cache-Control: no-store`, including errors.
Successful responses are JSON, with camelCase fields, JSON numbers for XP,
levels and counts, booleans for status, string UUIDs, and UTC ISO-8601
timestamps. Timestamps may include fractional seconds.

### 15.1 Get Profile

`GET /profile` refreshes the user's currently verifiable achievements before
returning `200 OK`. It works for accounts without an active simulation.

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
  "totalAchievements": 14
}
```

`xpIntoLevel` is total XP minus the current level minimum. `xpToNextLevel` is
the next level minimum minus total XP. `xpRequiredForLevel` is the difference
between the two level minimums. `levelProgress` is the fraction
`xpIntoLevel / xpRequiredForLevel` in the half-open interval [0, 1).
Achievement counts use the same visibility rule as the catalog. See the
[level formula](overview.md#5-achievements--progression).

### 15.2 List Achievements

`GET /achievements` refreshes currently verifiable achievements and returns
`200 OK` with the visible catalog sorted by code.

```json
{
  "achievements": [
    {
      "code": "ACCOUNT_OPENED",
      "name": "Account Opened",
      "description": "Create your first simulation.",
      "xpReward": 20,
      "iconKey": "achievement_account_opened",
      "unlockedColor": "#87CFA5",
      "isUnlocked": false,
      "unlockedAt": null
    }
  ]
}
```

Include active achievements and inactive achievements the account previously
unlocked. Inactive locked achievements are omitted. A locked item has an
explicit JSON null in `unlockedAt`. `unlockedColor` is a `#RRGGBB` string or
an explicit null if the catalog omits a color.
