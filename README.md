# Unplug

A free, private Android app blocker with focus sessions. No account, no ads, no internet access: everything stays on your phone.

## Features

- **Block list**: pick any installed apps to block.
- **Focus sessions**: 5 minutes to 3 hours, with quick presets. A countdown shows in the app and in a notification.
- **Strict mode**: you can't end the session early, unblock apps, or loosen any setting until the timer runs out.
- **Schedules**: block your apps automatically at set times on chosen days (for example weekdays 9:00–17:00).
  Windows can run overnight (for example 23:00–07:00).
- **Pause instead of block**: opening a blocked app shows a breathing pause (5–30 seconds), then lets you in for a few
  minutes (1–15). Strict sessions always block.
- **Block all the time**: keep the chosen apps blocked even with no session or schedule running.
- **YouTube Shorts and Instagram Reels blocking**: keep YouTube and Instagram but leave their short-video players
  automatically (taps the app's Home tab, then Back, then the home screen as a last resort). Works all the time or only
  during sessions and schedules.
- **Block screen**: shows why the app is blocked (session, schedule or always) and how long is left.
- **Stats**: focus time today and over the last 7 days, completed sessions, and how many times blocking stopped you today.
- **Survives reboots**: an active session's countdown and end alarm are restored after a reboot or update, and the app asks
  to be exempt from battery optimisation so the phone doesn't close it.

## Install on your phone

1. Build the APK (see below) or download it from a release, copy it to your phone and open it.
   Allow "Install unknown apps" for your file manager or browser when asked.
   Or, with USB debugging on: `adb install app-debug.apk`
2. Open Unplug and allow notifications.
3. Tap **Open Accessibility settings**, find **Unplug**, and turn it on.
   - If the switch is greyed out (Android 13+ does this for apps installed outside the Play Store): go to
     Settings → Apps → Unplug, tap the **⋮** menu, choose **Allow restricted settings**, then turn it on again.
4. Tap **Allow background running** on the Focus tab.
   On vivo, Xiaomi, Oppo and similar phones, also set Unplug's battery usage to **Unrestricted** in the phone's settings.
5. In the **Apps** tab, tick the apps to block, then start a session from **Focus** or add a schedule in **Schedule**.

## How it works

`BlockerService` is an Accessibility Service. It listens for "a new window opened" events and reads the app's package
name. If that app is on your list and a session, schedule or "Block all the time" applies, it opens `BlockActivity` on top.

For Shorts and Reels it also reads the view IDs of the screen inside YouTube and Instagram (see `ShortForm.kt`) to spot
their short-video players. It never reads your messages or anything you type.

| File | What it does |
|---|---|
| `Store.kt` | All settings and state, saved in SharedPreferences; decides whether an app is blocked right now |
| `Schedule.kt` | Schedule time windows, including overnight ones |
| `BlockerService.kt` | Watches the foreground app and Shorts/Reels |
| `BlockActivity.kt` | The block screen and the breathing pause |
| `Notifier.kt` | Session notification and end-of-session alarm |
| `BootReceiver.kt` | Restores an active session after a reboot or update |

## Build it yourself

Needs JDK 17+ and the Android SDK (platform 35). Create `local.properties` with your SDK path
(`sdk.dir=...`) or set `ANDROID_HOME`.

```
gradlew.bat assembleDebug        # APK in app/build/outputs/apk/debug/
gradlew.bat testDebugUnitTest    # schedule and blocking-rule tests
```

## Limits

- Strict mode is a commitment device, not a lock. You can still turn off the Accessibility service in Settings or uninstall the app.
- Shorts and Reels are recognised by internal view IDs, so a YouTube or Instagram update can break detection until the
  IDs in `ShortForm.kt` are updated.
- The session-end notification uses an inexact alarm, so it can arrive a few minutes late. Blocking itself always stops on time.
