# Android progression

> This document describes the legacy simulator. For game requirements, see
> [GDD](GDD.md). For endpoints currently registered, see [API Reference](api.md).

Android uses the authenticated profile, achievement catalog, and progression
event routes in [API Reference §15](api.md#15-profile-and-progression).
The backend supplies XP, level thresholds, level progress, and achievement
metadata. Profile uses the active portfolio and Vico portfolio history.
Milestones shows the entire visible catalog with locked and unlocked
requirements. It uses an explicit icon mapping and a theme accent when the
server color is absent or invalid.

The Activity-scoped progression state and the global banner queue belong to
the authenticated session. Android reads progression on session activation,
after successful simulation creation, after a trade or idempotent replay,
and after a successful progression event. Profile and Milestones refresh
missing or failed state on entry and both provide manual refresh. The
shared poll runs every 30 seconds in the foreground. See
[Account Progression](architecture.md#45-account-progression) for request
ordering and notification deduplication.

## Manual verification

1. Configure the Android backend URL as described in
   [Android authentication setup](android-auth.md). Start the backend,
   apply the [achievement seed](database.md#21-users-and-progression),
   and use a new account plus an account with existing achievements.
2. On the simulation amount screen, open Profile. Verify account identity,
   level and XP, and the no-active-simulation message. Return to simulation
   setup and create a simulation. The Account Opened banner should appear
   over the app, and tapping it should open Milestones. Verify both locked
   and unlocked cards, counts, descriptions, rewards, and icons.
3. Open Profile after creation. Verify the current and next levels, XP
   values, progress bar, portfolio total and history. Compare the total and
   history with Portfolio. Simulate a network failure and retry the profile
   and portfolio reads. If prices are unavailable, verify the UI reports
   unavailable valuation.
4. Open an eligible USD stock on NASDAQ or NYSE. Open the 1Y chart and
   scroll it into view. Verify Long View appears after the plot loads.
   Repeat on another eligible stock and confirm no duplicate banner. With
   a fresh account or test fixture, verify an empty or failed chart and
   switching away before it loads do not send an event. Fail the event
   request separately and verify the chart remains usable and the retry
   action appears for temporary failures.
5. Execute BUY and SELL operations using eligible quotes during regular
   trading hours. Verify Profile and Milestones refresh after success.
   Use an account near a level threshold to check that achievement banners
   appear before Level Up and each stays visible about four seconds. Navigate
   while the queue is active and verify the next banner still appears.
6. Count requests to the profile and catalog endpoints with backend logs
   or an emulator traffic inspector. Verify one foreground poll, no new
   polling requests in the background, and a refresh on return. Sign out
   with a banner visible and sign in as a different user. Confirm the
   previous profile, catalog, and queue are cleared. Sign back in to an
   account with existing unlocks and confirm initial reads are silent.

## MVP limitations

Notifications exist in memory for the current authenticated session.
Achievements earned while the app is closed may already be part of the
initial baseline on the next login and produce no banner. If the initial
reads fail or race a first action, an unlock discovered only by a later
baseline read can also be silent. Explicit unlocks from the chart-view
event are queued even when the baseline is incomplete. There are no
delivery acknowledgments or push notifications.
