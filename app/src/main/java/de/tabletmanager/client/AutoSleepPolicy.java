package de.tabletmanager.client;

/** Local opt-in, bounded screen-off cycle. Android controls when its display sleeps. */
final class AutoSleepPolicy {
    static final String ENABLED="physicalSleepEnabled";
    static final String REMOTE_ALLOWED="physicalSleepRemoteAllowed";
    static final long MAX_SLEEP_MS=12L*60*60*1000;
    static final long PAUSE_GRACE_MS=2000;
    static boolean validTimeout(long timeout){return timeout>=5000&&timeout<=120000;}
    static long offDeadline(long readyAt,long timeout){return readyAt+timeout+15000;}
    static boolean canStart(boolean enabled,boolean foreground,boolean camera,boolean localWake,
                            boolean permissions,boolean noSecureLock,long timeout){
        return enabled&&foreground&&camera&&localWake&&permissions&&noSecureLock&&validTimeout(timeout);
    }
    // No remote changes in ordinary Android background/sleep. The local permission
    // is separate from the existing VIS settings grant; never auto-enable camera,
    // notifications, local wake or change the device lock/timeout.
    static boolean canChangeRemotely(boolean allowed,boolean foreground,boolean enable,
                                     boolean camera,boolean localWake,boolean permissions,
                                     boolean noSecureLock,long timeout){
        return allowed&&foreground&&(!enable||canStart(true,foreground,camera,localWake,permissions,noSecureLock,timeout));
    }
    static boolean canUseSleepingApi(boolean armed,boolean owned,boolean interactive,boolean secure){
        return armed&&owned&&!interactive&&!secure;
    }
    static boolean sleepingCommandAllowed(String command){
        return "display.blank".equals(command)||"display.brightness".equals(command);
    }
    static boolean freshMotion(long since,long eventAt,long now){
        return since>=0&&eventAt>=since&&eventAt-since>=WakeTestPolicy.SETTLE_MS
            &&eventAt<=now&&now-eventAt<=1500L;
    }
}
