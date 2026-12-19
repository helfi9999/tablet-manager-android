package de.tabletmanager.client;

/** The startup preference is explicit, and never bypasses Android's activity restrictions. */
final class StartupPolicy {
    static final String PREFS_NAME="tablet-manager";
    static final String AUTO_START="autoStartOnBoot";
    static final String FULLSCREEN="fullscreenOnStart";
    static final String BOOT_COMPLETE="android.intent.action.BOOT_COMPLETED";
    static final String FROM_BOOT="de.tabletmanager.client.FROM_BOOT";

    static boolean shouldHandle(String action,boolean enabled) {
        return enabled&&BOOT_COMPLETE.equals(action);
    }
    static boolean directLaunch(int sdk) {
        return sdk>=25&&sdk<29;
    }
    static String mode(boolean enabled,int sdk,boolean notificationsAllowed) {
        if(!enabled)return "off";
        if(directLaunch(sdk))return "direct";
        return notificationsAllowed?"notification":"notificationBlocked";
    }
    static boolean waitForWifi(boolean fromBoot,boolean wifiAvailable) {
        return fromBoot&&!wifiAvailable;
    }
}
