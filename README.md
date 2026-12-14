# PackMyBag Game

PackMyBag Game is a turn-based Android investment strategy game in development.
The goal is to grow a portfolio of virtual USD over 60 game days. Each run
will have its own simulated stock market, events and startup opportunities.
No real money or real trades are involved.

## Current status

Android supports registration, sign-in, session restoration, logout and
account progression. The server also exposes active simulation lookup,
simulation creation and transaction history using the existing simulator
model. Android opens Profile when no simulation exists.

The playable loop is pending. Game creation, market simulation, trading,
portfolio valuation and Next Day are not yet available together. See the
[Game Design Document](docs/GDD.md) for MVP priorities and open questions.

## Repository

| Directory | Contents |
| --- | --- |
| [android](android/) | Kotlin and Jetpack Compose client |
| [backend](backend/) | Ktor REST server with JDBC |
| [database](database/) | PostgreSQL scripts for the existing simulator |
| [docs](docs/) | Design and implementation notes |

## Development

Start with [Android authentication and local setup](docs/android-auth.md)
and the [backend guide](backend/README.md). See the [API reference](docs/api.md)
for available endpoints and the [Android progression guide](docs/android-progression.md)
for manual checks.

The [architecture](docs/architecture.md) and [database notes](docs/database.md)
describe the transition to the game.
