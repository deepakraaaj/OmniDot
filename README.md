# OmniDot

OmniDot is a calm, local-first Android app for small automations and daily goals.

- **Workflows** — "when this happens, do that": charger, battery, unlock, headphones, Wi-Fi,
  WhatsApp notifications and remote triggers → speak in a calm voice, notify, vibrate,
  call webhooks (Discord, Slack, Home Assistant, n8n) and more.
- **Goals** — small 🌱, medium 🌊 and big ⛰️ goals with a daily check-in. Your lock screen
  shows one dot per day in the colour and shape of your biggest win.
- **Lock screen views** — Goals, Year in dots, Life in weeks; refreshed after each check-in
  and at midnight once you've applied it.
- **Playful redesign (1.3)** — a bolder, tactile look with a new app icon. Put words on your
  lock screen: a daily line (your own or built-in, with font and size styles) and an optional
  watermark behind the dots. The evening reminder is a rich check-in with its own chime, and a
  streak alert nudges you late in the day when a streak would end tonight.

## Permissions

| Permission | Why |
|---|---|
| Set wallpaper | Draw the lock screen dots |
| Run at startup | Reschedule the midnight refresh and check-in reminder |
| Notifications | Check-in reminders and "show notification" workflows |
| Internet, network state | Webhook workflows, Wi-Fi triggers, syncing with your own computer, and looking for new versions on GitHub |
| Install apps | Updating OmniDot from inside the app |
| Vibrate | "Vibrate" workflows |
| Notification access (optional) | WhatsApp message triggers |

Device-event triggers currently work while OmniDot is running; background reliability is next.

## Build

Requires the Android SDK 35. Gradle provisions JDK 17 automatically.

    ./gradlew testDebugUnitTest assembleDebug

The debug APK is written to `app/build/outputs/apk/debug/`.

## Release

The app finds new versions through the latest GitHub release. Raise `versionCode` and `versionName`, write
`app/src/main/assets/whats-new.json` for that version, and attach both files to the release `v<version>`:
`OmniDot-v<version>.apk`, signed with the same key as before, and `whats-new.json`.

## Fonts

Nunito, Bebas Neue, Playfair Display, Caveat, Inter, Newsreader and JetBrains Mono are bundled under the SIL Open Font License 1.1. Licence texts are in [licenses](licenses).

## License

Apache License 2.0. See [LICENSE](LICENSE).
