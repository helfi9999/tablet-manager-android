# Tablet Manager Android

![Tablet Manager](tablet-manager.png)

Android client for [ioBroker.tablet-manager](https://github.com/helfi9999/ioBroker.tablet-manager). Android 7.1+; local VIS/VIS-2 display and REST control. Apple iOS/iPadOS is planned separately, not supported by this app.

## Installation / Updates

[Signed APK releases](https://github.com/helfi9999/tablet-manager-android/releases). Existing installations up to 0.3.0 must first receive signed bridge version 0.3.1 from the [old repository](https://github.com/helfi9999/ioBroker.tablet-manager/releases). Keep the existing app installed. Package ID `de.tabletmanager.client` and signing key must remain unchanged. Version 0.3.1 (code 13) changes the update repository only.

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
