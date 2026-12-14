# Android progression

## Current behavior

Profile and Milestones use the authenticated [progression API](api.md#15-profile-and-progression).
The server supplies XP, level progress and achievement metadata. The current
catalog belongs to the simulator. Game achievements and end-of-run XP are
planned in the [GDD](GDD.md).

The activity-scoped `ProgressionViewModel` loads the catalog and then the
profile when a session starts. It polls every 30 seconds in the foreground.
Screens can refresh missing or failed data on entry. A failed request
leaves the last successful data visible when available.

Initial reads establish a baseline. Later unlocks queue achievement banners
before a level-up banner. The queue lives in memory and resets with the
session. Unlocks already present at the first successful read may be silent.

## Manual checks

1. Follow [local setup](android-auth.md). Use a disposable simulator database
   with the [existing catalog](../database/seed_achievements.sql).
2. Sign in and check that Profile and Milestones show the server values.
   Refresh with the server unavailable, restore connectivity and retry.
3. Observe requests while the app is foregrounded, then background it.
   Verify polling stops and resumes when the app returns.
4. Sign out and switch accounts. Check that the previous account's profile,
   catalog and queued banners are cleared.
