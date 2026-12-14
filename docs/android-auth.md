# Android Authentication

## Local setup

1. Set `DB_JDBC_URL`, `DB_USERNAME`, and `DB_PASSWORD` for a PostgreSQL
   database initialized with the [existing simulator schema](../database/packmybag_schema.sql).
   Configure `AUTH_JWT_SIGNING_KEY` as described in the
   [backend README](../backend/README.md). Start the backend with
   `gradlew.bat run` from `backend/`.
2. Run the Android debug build in the Android Emulator. Its default API
   base URL is `http://10.0.2.2:8080`, which reaches the development
   machine. On Android 17 and higher, grant the debug build local network
   access after installing it with
   `adb shell pm grant com.am24.packmybag android.permission.ACCESS_LOCAL_NETWORK`.
   See [Android local network permissions](https://developer.android.com/privacy-and-security/local-network-permission).
3. To use another URL, set `PACKMYBAG_API_BASE_URL` in your Gradle user
   properties or pass `-PPACKMYBAG_API_BASE_URL=https://api.example.com`
   when building. Set an HTTPS URL for release builds. Debug builds allow
   HTTP for the emulator host alias and loopback addresses. To use a USB
   device with a local server, run `adb reverse tcp:8080 tcp:8080` and
   build with `-PPACKMYBAG_API_BASE_URL=http://127.0.0.1:8080`.

## Session behavior

- Registration returns to sign-in after the server creates the account.
  Sign-in and session restoration both check for an active simulation
  before opening authenticated navigation.
- When restoring or refreshing a session, Android removes the previous
  refresh token from persistent storage before sending it. If the process
  stops or the outcome is uncertain, the user signs in again instead of
  resending a potentially consumed token.
- Use **Profile → Exit** to revoke the current session. If logout fails
  and the session is still available, the app shows an error and allows
  another attempt. If a refresh fails on the way to logout, the app can
  clear the local session without receiving confirmation of server
  revocation.

The [API reference](api.md#4-authentication) defines the server contracts.

## Current navigation after sign-in

Android shows a loading indicator while looking up the active simulation.
An active simulation opens the home flow even when cash is zero. The
documented absence response opens Profile. A failed lookup offers retry.
The activity-scoped simulation ViewModel survives configuration changes
and clears its state when the session ends.

When no game is active, Profile offers Start game. Android sends a bodyless
POST and disables repeat submissions while waiting. A conflict or uncertain
result triggers another lookup before a retry.
See [Game lifecycle](api.md#5-game-lifecycle).
