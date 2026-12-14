# PackMyBag Game

PackMyBag Game is a turn-based Android investment strategy game in development.
The goal is to grow a portfolio of virtual USD over 60 game days. Each run
will have its own simulated stock market, events and startup opportunities.
No real money or real trades are involved.

## Current status

Android supports registration, sign-in, session restoration, logout and
account progression. Profile offers Start game when no game is active.
The server initializes a separate market for each game and returns the
active game on sign-in. Transaction history and progression still use
simulator logic.

The playable loop is pending. Daily market changes, trading,
portfolio valuation and Next Day are still planned. See the
[Game Design Document](docs/GDD.md) for MVP priorities and open questions.

## Repository

| Directory | Contents |
| --- | --- |
| [android](android/) | Kotlin and Jetpack Compose client |
| [backend](backend/) | Ktor REST server with JDBC |
| [database](database/) | PostgreSQL schema and seed data for the game |
| [docs](docs/) | Design and implementation notes |

## Development

Start with [Android authentication and local setup](docs/android-auth.md)
and the [backend guide](backend/README.md). See the [API reference](docs/api.md)
for available endpoints and the [Android progression guide](docs/android-progression.md)
for manual checks.

The [architecture](docs/architecture.md) and [database notes](docs/database.md)
describe the transition to the game.
