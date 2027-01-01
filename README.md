# Tablet Manager Android

![Tablet Manager](tablet-manager.png)

Android client for [ioBroker.tablet-manager](https://github.com/helfi9999/ioBroker.tablet-manager). Android 7.1+; local VIS/VIS-2 display and REST control. Apple iOS/iPadOS is planned separately, not supported by this app.

## Installation / Updates

[Signed APK releases](https://github.com/helfi9999/tablet-manager-android/releases). Existing installations up to 0.3.0 must first receive signed bridge version 0.3.1 from the [old repository](https://github.com/helfi9999/ioBroker.tablet-manager/releases). Keep the existing app installed. Package ID `de.tabletmanager.client` and signing key must remain unchanged. Version 0.3.1 (code 13) changes the update repository only.

### 0.3.10 (code 22) – opt-in remote diagnostics (test build)

- Enable **Diagnoseabruf über ioBroker erlauben** locally in the app settings. It is off by default, independent of remote configuration, and cannot be changed through the API. Disabling local REST control revokes the grant.
- Authenticated read-only `GET /api/diagnostics` returns the existing bounded history (up to 300 lines) as JSON. It is available in the foreground or during an already supported, owned physical display-off cycle. No wake, file browsing, remote clearing, new permission, or generic background access.
- The existing private-Wi-Fi HTTP API is unencrypted; use a trusted network only, no port forwarding. The history contains event timing and device state but no tokens, VIS URLs, request bodies or camera images. Use Adapter 0.3.13 or later for the Admin diagnostic view.
- Includes the 0.3.9 wake recovery changes. Test in-place installation with the existing signing key before publishing.

### 0.3.9 (code 21) – VIS recovery after physical display sleep (test build)

- Pair WebView pause/resume with the Activity lifecycle. With automatic VIS recovery enabled, remember an actual armed, non-interactive display-off cycle and schedule one refresh on resume after at least 60 seconds. A successful HTTP probe of the configured runtime is still required; honor the existing reload cooldown, blocked-page handling and latest VIS route (including its fragment). Ordinary resumes and shorter sleeps do not request an additional reload.
- Add local diagnostics for the scheduled wake refresh (sleep duration) and actual automatic reload request, without logging VIS URLs or credentials. HTTP reachability does not verify widget freshness; exercise the clock and data widgets after long and short sleep on target tablets before publishing.
- No changes to camera processing, physical sleep/wake, REST authentication or Android permissions. Requires the existing production signing key for in-place installation.

### 0.3.8 (code 20) – remote display-off configuration (experimental)

- Separate local opt-in **Display-Aus-Fernkonfiguration erlauben** (off by default), in addition to the existing remote configuration permission. Authorized ioBroker clients can change `physicalSleepEnabled` through the authenticated settings API while the app is visible. Camera/local-wake settings, Android notification and camera permissions, screen lock and system timeout remain local. Enabling requires all existing physical-sleep prerequisites; unsupported requests reject the entire patch.
- Enabling takes effect on the next new blank cycle; disabling cancels a preparing/armed cycle when the app is visible. Wake a sleeping tablet before changing settings. Status reports the separate grant, saved option, armed state, current sleep status and Android timeout in seconds (read-only). No new Android permissions and no change to physical wake/camera processing. Test long-duration display-off on each device before relying on it.

### 0.3.7 (code 19) – REST recovery (experimental)

- Check the actual HTTP listener on its own private Wi-Fi address every minute when idle, without credentials or commands. Two consecutive probe failures trigger a listener rebind. A local probe does not establish that ioBroker can reach the tablet.
- If regular authenticated status requests (at most two minutes apart) cease for five minutes, rebind the listener even if the local probe succeeds. Retry at most once per 15 minutes until status requests return. No periodic idle rebind if regular status requests were never observed. Rebind on Wi-Fi network identity changes even when the IP stays the same. Keep foreground/supported sleep rules, authentication and private-address binding unchanged.
- Diagnose local probe state and age of the last accepted authenticated status request; log recovery reasons. Five-minute heartbeat keeps roughly a day of quiet history in the 300-line rolling log. Does not log tokens, URLs or request contents. No new Android permissions, no changes to motion, VIS or charging logic.

### 0.3.6 (code 18) – network stability (experimental)

- Keep using a validated private Wi-Fi network when Android changes the default route; fall back only to a unique eligible Wi-Fi, not VPN or mobile networks. The REST listener still binds only to that private IPv4 address. A real network loss can still interrupt the API.
- Do not reload VIS after a single failed health probe; require two consecutive failures, or an explicit page error or detected Wi-Fi loss. Existing retry limits remain.
- Recheck the window keep-awake flag while visible and not in an intentionally armed display-off cycle. In black overlay mode, a long Android screen timeout can help on devices that ignore this flag. No wake or REST access is added for ordinary Android background sleep.
- Local diagnostics retain up to 300 events and minute-by-minute health markers; export to a text file via the Android file picker, with no new storage permissions. REST status and command exceptions record only type and app code location.
- Private test build; physical display off and camera wake policy unchanged. Stability on target tablets still requires testing.

### 0.3.5 (code 17) – reliability diagnostics (experimental)

- Retry the authenticated, private-Wi-Fi REST listener every five seconds when the client is visible or during an explicitly armed screen-off cycle. Detect a closed, stalled or failed listener and rebuild it; discard stale setup attempts. No remote control is enabled for unrelated background use.
- **Geräteeinstellungen → Lokales Diagnoseprotokoll** shows up to 100 locally retained events, including Activity transitions, camera service state, Wi-Fi availability, REST listener health, VIS error codes and, on Android 11+, recent Android-reported process exit reasons. Copy or clear the log locally. No token, VIS address, request content or camera image is logged or transmitted. Android may not report every cause of a process exit.
- Crash records contain the exception type and app code location when possible. The Android crash handler still runs normally. A terminated process is not automatically relaunched, and OEM background restrictions can still interrupt the client.
- Camera service check failures are handled with a fallback and logged. Normal and physical screen-off modes and permission requirements remain unchanged. No new permissions. Long-range motion detection is unchanged pending diagnosis.
- This is a private test build while the Play Protect classification is being reviewed.

### 0.3.4 (code 16) – optional physical display sleep (experimental)

- Default operation remains the black overlay. Enable the front camera, local wake and **Display vollständig ausschalten (experimentell)** separately on the target tablet. Enable notifications. Set Android's own screen timeout to 15 seconds (not the adapter's inactivity delay). For a physically secured dedicated dashboard only, set the lock screen to None if appropriate. No device administrator or system-settings write permission is added.
- On the first `display.blank=true` command, the app shows the black overlay, starts the visible foreground camera service, checks for frames, then releases its own keep-screen-on flag. Android controls when the hardware sleeps; the timeout is not a guaranteed 15 seconds after the command. Disable Android's stay-awake-while-charging or screen saver options if they prevent physical sleep.
- Motion, the power button, or an authenticated `display.blank=false` command returns to the previous VIS, subject to firmware/network availability. While intentionally asleep, the existing authenticated private-WLAN API remains bound for status, blank and brightness only; other commands require the app in the foreground. Normal background restrictions remain. The service and partial wake lock run only during that cycle, with a notification stop action, no recording or image transmission, and a 12-hour maximum per cycle. The camera uses power even with the display off.
- If the camera fails, permissions change, or the timeout does not work, the app attempts to show VIS and disables physical sleep until the settings are saved again or the app restarts. The power button remains the fallback. Inspect **Display-Aus-Status** in device settings. Wi-Fi can become unavailable during sleep. This feature needs testing on the target firmware.
- The APK is an experimental update. Review the Play Protect classification before production distribution; do not disable Play Protect.

### 0.3.3 (code 15) – experimental compatibility test

- Manual, opt-in camera wake test for tablets whose LCD backlight remains bright with the normal black overlay. Normal operation is unchanged. No administrator access, automatic screen-off or boot activation.
- Enable the front camera and notifications, save, reopen settings and select **Kamera-Aufwecktest starten**. Wait for the ready message, press the physical power button, wait 5 seconds without motion, then move in front of the camera in adequate ambient light.
- The foreground camera service is visible through a notification with a stop action. It processes frames locally, with no recording or transmission; a bounded wake lock keeps the CPU awake during the test. The app attempts to turn the screen on after motion or on timeout/camera failure, but firmware can prevent it. The physical power button remains the fallback.
- The test ends when the screen wakes, or after the 20-second preparation / 45-second screen-off timeout; it does not persist in the background. The last result is visible in settings. Android can require unlocking; this test does not bypass the lock screen. Only use no screen lock on a dedicated, physically secured tablet if appropriate.
- This is a hardware compatibility test, not yet automatic physical display control via ioBroker.

### 0.3.2 (code 14)

- While the black display overlay is active, request the Android window brightness minimum (0.0 instead of 0.01). Keep the configured visible brightness and restore the current target when waking. Apply the brightness override again when the Activity resumes or regains window focus. Tap and local camera-motion wake remain available. No global brightness permissions or power-state changes are introduced.
- The actual lowest backlight level is controlled by the tablet hardware and Android firmware; the overlay is not a hardware screen-off operation.

Deutsch: Beim Ausblenden wird die niedrigste verfügbare Displayhelligkeit angefordert. Beim Einblenden wird der zuvor eingestellte bzw. zwischenzeitlich aktualisierte Helligkeitswert verwendet. Tippen und lokale Kamera-Bewegung bleiben als Aufweckmethoden erhalten. Die tatsächlich erreichbare Dunkelheit hängt vom Gerät ab.

Deutsch: APK herunterladen und als Update installieren, nicht deinstallieren. VIS-Adresse und Token bleiben bei identischer Signatur erhalten. REST nur im geschützten WLAN verwenden, keine Internet-Portfreigabe. Weitere Einrichtung und Funktionsbeschreibung im Adapter-README.

## Build and release

Java 17, Gradle 8.9, Android SDK 35. Use the existing PKCS12 signing key via GitHub Actions secrets `TABLET_MANAGER_KEYSTORE_BASE64` and `TABLET_MANAGER_KEYSTORE_PASSWORD`. Never share or regenerate the existing production key. Run the signed workflow manually on main, initially with publish_release disabled. Verify the certificate against the installed production APK and test installation before publishing. Automatic publishing is deliberately disabled during migration; re-enable after verification. Debug APKs are not production updates.

## License
MIT; maintainer helfi9999 (helfi9999@gmail.com).
