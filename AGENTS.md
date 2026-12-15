# PackMyBag Game - Agent Instructions

## Scope and sources

PackMyBag Game is a turn-based Android investment strategy game with virtual USD and a simulated market for each run. The monorepo contains the Android app in `android/`, the server in `backend/`, PostgreSQL scripts in `database/`, and project documentation in `docs/`.

- Use the [Game Design Document](docs/GDD.md) as the primary source of functional requirements. Follow its P0 scope and delivery plan to ship the MVP in four partial development days. Take on P1 only if time permits and defer P2 until after the demonstration.
- Read the relevant implementation, schema, and [architecture](docs/architecture.md), [database](docs/database.md), and [API](docs/api.md) docs before changing behavior. These may still describe the previous simulator. Report discrepancies and distinguish current behavior from planned work.
- Leave open requirements open until resolved. Treat provisional balance values as subject to playtesting.

## Architecture and game state

- Keep Ktor and PostgreSQL/JDBC on the backend and Kotlin and Jetpack Compose on Android. Use a separate game database and leave legacy data in the original database. PostgreSQL is the single source of game state.
- Use REST for game data and remove the legacy WebSocket flow. Remove obsolete simulator functionality, including Tiingo, ADTV, real trading sessions, and background quote and snapshot schedulers. Remove obsolete endpoints and callers as part of the transition.
- Keep game rules authoritative on the server. Separate API handling, game logic, persistence, and integrations. Validate inputs and handle failures explicitly. Keep credentials and secrets outside source code.
- Prefer simple solutions and reuse compatible code, including authentication, trading, portfolio, progression, and Compose components. Follow existing navigation patterns, keep UI separate from game logic, and use lifecycle-aware state. Explain any new dependency and get approval before introducing a new architecture, framework, or major dependency.

## Game integrity

- Advance game time only through Next Day. Use the in-game day for price history, transactions, startup maturities, and portfolio snapshots. Use the current server-generated game price for trades and validate the expected day, asset status, and available cash or holdings. Follow the GDD for commissions, calculations, and precision, and preserve trade idempotency via `client_request_id`.
- Execute each Next Day in a single PostgreSQL transaction under a simulation-level lock shared with trading. Apply the whole transition atomically, including the day or final result, payouts, and progression. Make retries return the recorded outcome without advancing another day, rerolling the market or events, or repeating payouts or XP awards.
- Enforce one active game per account. Archive finished runs and preserve history, XP, levels, and achievements across new games. Follow the GDD for lifecycle, market, and economy rules.

## Workflow and verification

- For a non-trivial change, inspect code and docs, explain current behavior and the problem, propose a concise plan with affected files and trade-offs, and wait for approval. Make small, explicitly requested edits directly unless they affect game rules, database structure, security, or public APIs.
- Keep changes focused. Temporary build failures are acceptable during structural changes. Verify compilation and affected functionality after each major stage.
- Add or update relevant tests when practical. Prioritize GDD critical checks, including Next Day retries and concurrency, trade validation, and one-time payouts and XP. Run applicable checks when the environment allows and report actual results and limitations. Never modify or delete tests merely to hide a failing build.
- Update `docs/api.md` whenever an endpoint is added, changed, or removed. Keep contracts aligned with handlers, DTOs, validation, and tests. Distinguish implemented endpoints from planned ones and keep detailed contracts in one place.

## Git and communication

- Do not commit, push, merge, rebase, or delete branches unless explicitly requested. Protect uncommitted user changes, avoid unrelated edits, and get approval for destructive commands. Never commit secrets.
- Prefer feature branches and pull requests for substantial code changes. The project owner may update documentation directly on `main`.
- After each completed code change, suggest a Conventional Commit message following the [Commit Message Rules](.agents/commit-messages.md). For non-trivial changes, include a body describing the motivation, solution, and resulting behavior or guarantees.
- Communicate in Ukrainian. Keep code identifiers, technical documentation, and commit messages in English. Explain important decisions and trade-offs, offer hints when asked for guidance, and clarify significant ambiguities.
- After implementation, summarize the changes, affected files, checks run, and any remaining limitations or next steps.

### Autonomous Execution and Verification

- Execute assigned tasks autonomously without requesting intermediate user approval.
- Make implementation decisions within the assigned scope and follow the GDD.
- Run all necessary commands, builds, compilation checks and supported unit tests independently.
- Do not run tests requiring a real PostgreSQL instance, Docker or Testcontainers.
- Do not start Docker containers or modify external databases.
- Do not request user assistance for actions that can be completed independently.
- Resolve implementation and compilation issues before reporting completion.
- Report skipped tests, verification results and unresolved issues.
- Do not commit or push changes unless explicitly requested.
