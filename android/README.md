# Android game screens

The Android app uses the existing Compose theme, typed Navigation Compose
destinations, bearer-token refresh and Android Keystore token storage.
Use the game database and seed from the [database setup](../docs/database.md#initialization)
with the connection settings in the [backend README](../backend/README.md).
The [Android authentication guide](../docs/android-auth.md#local-setup) describes
the debug base URL and device setup.

## Game flow

After sign-in or session restoration, the activity-scoped GameViewModel
loads the active run. The documented absence response opens Start Game.
An active run opens Home, including when its cash balance is zero. The
authenticated graph includes Market, Portfolio, Ventures, Transactions,
Milestones, Profile, Settings and Game Result.

Start Game shows the current MVP rules and fixed values from the GDD and
backend GameConfig. The lifecycle API exposes run settings only after
creation or restoration. If server defaults change, update the pre-game
display to match. Home uses the active game for day, difficulty, market
trend and victory target, and the portfolio response for equity, return,
cash, stock value and locked capital. The victory bar shows equity as a
share of the target.

Home shows the latest market event received in a Daily Report for the
current run. The API has no news feed or historical event lookup, so a
restored run may show an empty news state until the next event arrives.
Daily Report shows closing equity and change when supplied, along with
recorded events, startup outcomes and payouts, difficulty transitions,
and unlocked achievements. Confirming the final report opens Game Result.
Game Result displays the server's final equity, initial capital, target,
profit or loss, return, completed days, trade count and completion XP.
A recorded loss before all days are completed is shown as early defeat,
including a loss during an open final day. Play Again returns to Start
Game for confirmation. Creating another run resets the run screens and
daily reports while the account retains its progression.

The game repository follows the implemented route contracts in the
[API reference](../docs/api.md). The simulator wording in its introduction
and in the older Android guides predates these contracts. Market
prices, equity, venture amounts and quantities use decimal strings on the
wire and BigDecimal in Android. Gameplay displays server day, balances
and outcomes.

## Market and trading

Market reads the selected run's catalog. Search matches ticker and
company name, and sector chips filter the catalog. Game synchronization
reloads the market and asset data after Next Day, trade execution or a
manual refresh. Changing runs resets the navigation and market filters.

Asset Details takes position values from the server portfolio, including
weighted average cost and unrealized profit or loss. The price chart
reuses HistoricalLineChart and the existing Vico version (2.4.3). Its
7D, 14D, 30D and ALL filters work locally and end on the latest stored
closing day. The initial price appears on Day 0, and zero prices after
bankruptcy remain visible. Game Result links to the archived market in
read-only mode.

Trade preview accepts up to six quantity decimals. It rounds gross and
the 0.25% fee on gross separately to cents using HALF_UP. MAX BUY finds
the largest affordable quantity using the rounded fee. SELL supports
positive gross below $1 and accepts zero gross only for full liquidation.
Estimates use the displayed price and the server validates the order at
execution. A successful trade reloads game and portfolio state and sends
newly unlocked achievements to the shared progression queue. The queue's
existing deduplication covers retried trades and catalog refreshes.

Game mutations run one at a time. A failed or uncertain create triggers
an active-run lookup before another create is allowed. For an uncertain
Next Day, trade or venture investment, the retry sends the original
request ID and expected day with the original payload. A rejection such
as STALE_DAY reloads the active run and requires a new action. An active
run reload also refreshes the portfolio and screen reads. Home hides the
portfolio and blocks mutations when the two reads disagree on run, day,
or cash. Mutations refresh permanent progression. If a known run ends
without a daily report, the server result opens Game Result directly.
Profile and Milestones load account-scoped progression on sign-in and
offer manual refresh. Both show the server's level, total XP and level
progress. Milestones lists the ten seeded GDD achievements with their
server descriptions, rewards and unlock states.

Creation, Next Day, trades and startup investments forward the achievement
awards in their server receipts. The authenticated app shows one banner
at a time for three seconds while visible in the foreground. Banners
wait while a Daily Report or authentication dialog is open. The account
queue deduplicates unlocks by code across receipts and catalog reads
and clears on logout.

Pending mutations, the daily report and the known run ID live in the
activity ViewModel. They survive configuration changes and clear on
logout. A run replacement clears its report while an unconfirmed request
retains its original game ID for replay. The ViewModel shows each completed day's
report once, including when a retry returns a stored response. Process
restart restores the active run.
The API provides neither a latest archived-run lookup nor a daily report
lookup by day, so after process death the app can only restore an active
run through the current API.

## Portfolio, transactions and ventures

Portfolio shows the current equity, its cash, stock and locked-capital
components, total return, and realized and unrealized stock P&L. Holdings
link to Asset Details. Bankrupt shares keep their quantity and show zero
market value. The equity chart uses stored closing snapshots and includes
the Day 0 opening point when available. Stock transaction pages keep
server ordering and display the execution day, price, quantity, commission,
net cash paid or received, and realized P&L for sales.

Ventures uses the offer and category terms returned by the server. It
shows category unlock days, offer expiry and the last eligible investment
day when it differs from expiry. The investment dialog accepts $100–$3,000
up to available cash and previews each possible payout and profit or loss
with the server's cent rounding. Each confirmed investment locks its
principal until maturity. The server supplies the resolved outcome and
payout. Investments still open at early defeat are shown as unsettled.

Portfolio and Ventures reload when shared game state refreshes. An
unconfirmed investment can be retried through the shared request action,
which reuses the original ID, amount, offer and expected day. A server
stale-day rejection refreshes the screens and requires a new confirmation.
Confirmed venture achievements enter the shared progression queue. Game
Result links to the archived portfolio and venture history.

## Verification

Run `.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --console=plain`
from this directory. The game repository and ViewModel tests use simulated
HTTP responses. Market tests cover history windows, quantity precision,
rounded commission, MAX BUY and full liquidation. Auth tests exercise
session rotation with a local HTTP server.
