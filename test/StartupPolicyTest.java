package de.tabletmanager.client;

public final class StartupPolicyTest {
    private static void check(boolean value,String label) {
        if(!value)throw new AssertionError(label);
    }
    public static void main(String[] args) {
        check(!StartupPolicy.shouldHandle(StartupPolicy.BOOT_COMPLETE,false),"opt-in required");
        check(StartupPolicy.shouldHandle(StartupPolicy.BOOT_COMPLETE,true),"boot with opt-in");
        check(!StartupPolicy.shouldHandle("android.intent.action.MY_PACKAGE_REPLACED",true),"do not launch after update");
        check(!StartupPolicy.shouldHandle("android.intent.action.LOCKED_BOOT_COMPLETED",true),"wait until unlocked");
        check(!StartupPolicy.shouldHandle(null,true),"invalid event");
        for(int sdk=25;sdk<=28;sdk++)check(StartupPolicy.directLaunch(sdk),"legacy Android direct launch");
        for(int sdk=29;sdk<=36;sdk++)check(!StartupPolicy.directLaunch(sdk),"modern Android notification only");
        check("off".equals(StartupPolicy.mode(false,25,true)),"disabled");
        check("direct".equals(StartupPolicy.mode(true,25,false)),"Android 7 direct");
        check("notification".equals(StartupPolicy.mode(true,35,true)),"modern notification");
        check("notificationBlocked".equals(StartupPolicy.mode(true,35,false)),"permission disabled");
        check(StartupPolicy.waitForWifi(true,false),"boot waits for Wi-Fi");
        check(!StartupPolicy.waitForWifi(true,true),"connected at boot");
        check(!StartupPolicy.waitForWifi(false,false),"ordinary app launch unchanged");
        // Preference names must be distinct from existing token/startUrl keys.
        check("tablet-manager".equals(StartupPolicy.PREFS_NAME),"reuse existing settings namespace");
        check(!StartupPolicy.AUTO_START.equals(StartupPolicy.FULLSCREEN),"separate preferences");
        System.out.println("StartupPolicyTest passed");
    }
}
