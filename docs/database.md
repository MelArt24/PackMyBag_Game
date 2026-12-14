# PostgreSQL database status

## Existing simulator

The backend still uses the [simulator schema](../database/packmybag_schema.sql)
for accounts, sessions, simulation records, transaction history and progression.
The repository also contains an [authentication migration](../database/migrations/002_auth_sessions.sql)
and the [simulator achievement seed](../database/seed_achievements.sql).
The schema already includes session tables. The migration is for older
installations. Use a disposable database for local checks.

## Planned game database

The game will use a separate PostgreSQL database. Leave the original
simulator database and its data intact. The existing SQL files do not
define the game schema.

Table definitions, constraints and setup instructions for the game are
deferred to Database Redesign. See the [architecture](architecture.md)
for transaction boundaries and the [GDD](GDD.md) for game requirements.
