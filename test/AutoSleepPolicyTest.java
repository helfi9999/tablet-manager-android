package de.tabletmanager.client;

public final class AutoSleepPolicyTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        check(AutoSleepPolicy.canStart(true,true,true,true,true,true,15000),"opt-in and prerequisites");
        check(!AutoSleepPolicy.canStart(false,true,true,true,true,true,15000),"default off");
        check(!AutoSleepPolicy.canStart(true,false,true,true,true,true,15000),"foreground required");
        check(!AutoSleepPolicy.canStart(true,true,false,true,true,true,15000),"camera required");
        check(!AutoSleepPolicy.canStart(true,true,true,false,true,true,15000),"local wake required");
        check(!AutoSleepPolicy.canStart(true,true,true,true,false,true,15000),"permissions required");
        check(!AutoSleepPolicy.canStart(true,true,true,true,true,false,15000),"secure lock never bypassed");
        check(!AutoSleepPolicy.canStart(true,true,true,true,true,true,600000),"long timeout fallback");
        check(AutoSleepPolicy.canChangeRemotely(true,true,true,true,true,true,true,15000),"remote opt-in with all prerequisites");
        check(!AutoSleepPolicy.canChangeRemotely(false,true,true,true,true,true,true,15000),"explicit separate local permission required");
        check(!AutoSleepPolicy.canChangeRemotely(true,false,true,true,true,true,true,15000),"no background setting changes");
        check(!AutoSleepPolicy.canChangeRemotely(true,true,true,false,true,true,true,15000),"no remote camera enable");
        check(!AutoSleepPolicy.canChangeRemotely(true,true,true,true,false,true,true,15000),"no remote local wake enable");
        check(!AutoSleepPolicy.canChangeRemotely(true,true,true,true,true,false,true,15000),"no remote permission grant");
        check(!AutoSleepPolicy.canChangeRemotely(true,true,true,true,true,true,false,15000),"never bypass secure lock");
        check(!AutoSleepPolicy.canChangeRemotely(true,true,true,true,true,true,true,600000),"system timeout remains local");
        check(AutoSleepPolicy.canChangeRemotely(true,true,false,false,false,false,false,-1),"disable remains possible even when prerequisites no longer hold");
        check(!AutoSleepPolicy.canChangeRemotely(false,true,false,true,true,true,true,15000),"disable also needs explicit permission");
        check(AutoSleepPolicy.offDeadline(1000,15000)==31000,"bounded wait for system timeout");
        check(AutoSleepPolicy.freshMotion(1000,4500,4550),"fresh motion");
        check(!AutoSleepPolicy.freshMotion(1000,2000,2050),"ignore exposure settling");
        check(!AutoSleepPolicy.freshMotion(1000,4500,7000),"stale motion");
        check(!AutoSleepPolicy.freshMotion(-1,4500,4550),"not armed");
        check(AutoSleepPolicy.canUseSleepingApi(true,true,false,false),"controlled screen-off API");
        check(!AutoSleepPolicy.canUseSleepingApi(true,false,false,false),"no session ownership");
        check(!AutoSleepPolicy.canUseSleepingApi(true,true,true,false),"interactive background forbidden");
        check(!AutoSleepPolicy.canUseSleepingApi(false,true,false,false),"unarmed forbidden");
        check(!AutoSleepPolicy.canUseSleepingApi(true,true,false,true),"secure lock forbidden");
        check(AutoSleepPolicy.sleepingCommandAllowed("display.blank"),"wake command");
        check(AutoSleepPolicy.sleepingCommandAllowed("display.brightness"),"brightness command");
        check(!AutoSleepPolicy.sleepingCommandAllowed("settings.apply"),"no hidden remote settings");
        check(!AutoSleepPolicy.sleepingCommandAllowed("browser.url"),"no hidden navigation");
        check(!AutoSleepPolicy.sleepingCommandAllowed("commands.speak"),"no hidden TTS");
        System.out.println("AutoSleepPolicyTest passed");
    }
}
