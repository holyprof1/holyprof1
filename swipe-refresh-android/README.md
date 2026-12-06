# Swipe Refresh v1.8 — Android

A simple user-authorized gesture timer, not connected to any specific app. It does not read window contents, active app names, or account data. It requires no internet permission.

Tap **START**. The app returns to Android Home; open whichever app you want yourself. The first swipe is attempted after **10 seconds**. After that, each new interval is chosen independently between **6 minutes 0 seconds and 8 minutes 0 seconds**, inclusive. The floating pill shows a countdown, and × hides the pill without stopping the timer. Open Swipe Refresh to view status or tap **STOP**. To redisplay a hidden pill, use the "Show floating timer" control.

Each gesture moves downward along the center of the screen from 20% to 50% of screen height over 550ms. Swipes only happen while Android reports the screen is unlocked and on. They can interfere with actions in other apps because no app detection is performed. The timer uses an Android Accessibility Service with canRetrieveWindowContent=false, and no network or analytics libraries. Android can suspend or revoke accessibility service access; the user must re-enable it manually.

An Accessibility gesture completion indicates a simulated swipe was dispatched and completed, not that any app actually refreshed. Automated activity can violate a site's rules and may be detectable. Variable timing is a convenience feature, **not a guarantee of stealth or account safety**. The app does not open or close other apps, impersonate a user, read screen data, or try to evade platform enforcement.

Build from source with Android SDK 35, Java 17, Gradle 8.9 or the GitHub Actions workflow on branch `swipe-refresh-android`. Sideloading may trigger Play Protect; don't disable security protections. This app is not physically device-tested.

## Accessibility reliability
The service reschedules after Android reconnects it, including after device reboot if the user-granted permission remains enabled. In-app status distinguishes an active service from an Android-disabled or disconnected service. A **Battery settings** shortcut opens the app's system settings so the user can set **Unrestricted** battery use, if available on their phone. This may reduce battery-related suspensions but cannot prevent Android or a phone manufacturer from revoking Accessibility; the app never tries to silently re-enable it. With the display off or device powered off, touchscreen gestures cannot be performed. The app does not force wake or unlock the phone.

## Service diagnostics and guarded callbacks
Version 1.6 records the latest lifecycle event and handled exception locally. Gesture and overlay operations are guarded so a recoverable Android window/gesture error does not necessarily crash the whole service. A failed overlay is not retried repeatedly; it can be restored explicitly. Stale callbacks are removed on disconnect. The diagnostics dialog displays this app's own historical process exit reasons on Android 11+ and can copy a report at the user's request. No screen content, package inspection, networking or permission bypass. The exact prior phone malfunction cannot be confirmed without device diagnostics. Build success alone does not establish 24-hour stability.

## Version 1.7 — movable timer and clearer accessibility status
Drag the floating countdown (or its surrounding padding) to move it; a short tap still opens controls, and × still hides it. The position is saved as fractions of the available display area and clamped after orientation changes. The overlay is non-focusable and does not consume touches outside its own bounds. START only opens Android Accessibility Settings when the service is not connected and neither enabled-service check finds the permission. If already enabled but not connected, the screen shows a reconnecting state and updates automatically; tap START once ready. STOP remains available during disconnection. No silent permission changes, screen-content access, or changes to gesture timing. Real-device verification is still required.

## Version 1.8 — accessibility status and recovery diagnostics

The Accessibility settings shortcut remains visible regardless of permission or connection state. The two platform permission readings and the live service connection are displayed separately; a failed read is not interpreted as a revoked permission. START opens settings only on a confirmed OFF reading; when the state is unknown or Android has not connected an enabled service, the user can open settings explicitly and retry when ready. STOP clears the saved deadline even if disconnected. The existing Android-managed reconnection preserves a valid pending deadline; stale queued START/STOP actions are removed. Diagnostics retain the last disconnect and reconnect separately and show the current timer request and permission sources. No new permissions, no change to package identity, gesture timing, or Android security controls.

### Device regression checklist (not yet executed)
- Fresh install: verify permanent Accessibility settings button and grant permission manually; confirm Connected and Ready.
- Start, press Home, reopen: confirm timer remains active and settings shortcut remains visible.
- Start, dismiss the activity from Recents, reopen: check status and diagnostics; if Android disconnected it, confirm distinct permission/connection readings and recovery when Android reconnects.
- Stop while disconnected: confirm saved timer deadline is cleared and reconnect does not restart it.
- Disable accessibility in Android settings: confirm the app does not silently re-enable permission; re-enable manually if desired.
- Check screen-off behavior and confirm no gestures while locked. Check movable overlay and hidden state.
- On MIUI, compare normal battery settings with user-selected No restrictions; capture diagnostics if a disconnect persists.

Android controls service binding. A normal app cannot guarantee reconnection after force-stop or permission revocation. No real-device stability claim is made until the above tests pass.
