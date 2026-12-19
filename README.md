# Tablet Manager Android

![Tablet Manager](tablet-manager.png)

Android client for [ioBroker.tablet-manager](https://github.com/helfi9999/ioBroker.tablet-manager). Android 7.1+; local VIS/VIS-2 display and REST control. Apple iOS/iPadOS is planned separately, not supported by this app.

## Installation / Updates

[Signed APK releases](https://github.com/helfi9999/tablet-manager-android/releases). Existing installations up to 0.3.0 must first receive signed bridge version 0.3.1 from the [old repository](https://github.com/helfi9999/ioBroker.tablet-manager/releases). Keep the existing app installed. Package ID `de.tabletmanager.client` and signing key must remain unchanged. Version 0.3.1 (code 13) changes the update repository only.

Deutsch: APK herunterladen und als Update installieren, nicht deinstallieren. VIS-Adresse und Token bleiben bei identischer Signatur erhalten. REST nur im geschützten WLAN verwenden, keine Internet-Portfreigabe. Weitere Einrichtung und Funktionsbeschreibung im Adapter-README.

## Build and release

Java 17, Gradle 8.9, Android SDK 35. Use the existing PKCS12 signing key via GitHub Actions secrets `TABLET_MANAGER_KEYSTORE_BASE64` and `TABLET_MANAGER_KEYSTORE_PASSWORD`. Never share or regenerate the existing production key. Run the signed workflow manually on main, initially with publish_release disabled. Verify the certificate against the installed production APK and test installation before publishing. Automatic publishing is deliberately disabled during migration; re-enable after verification. Debug APKs are not production updates.

## License
MIT; maintainer helfi9999 (helfi9999@gmail.com).
