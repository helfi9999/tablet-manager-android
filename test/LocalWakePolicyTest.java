package de.tabletmanager.client;

public final class LocalWakePolicyTest {
    private static void check(boolean value,String message) {
        if(!value)throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(LocalWakePolicy.shouldWake(true,true,true,1000,2000,2050),"fresh local motion wakes overlay");
        check(!LocalWakePolicy.shouldWake(false,true,true,1000,2000,2050),"opt-in required");
        check(!LocalWakePolicy.shouldWake(true,false,true,1000,2000,2050),"foreground required");
        check(!LocalWakePolicy.shouldWake(true,true,false,1000,2000,2050),"already visible");
        check(!LocalWakePolicy.shouldWake(true,true,true,2000,1500,2050),"event predates blanking");
        check(!LocalWakePolicy.shouldWake(true,true,true,1000,1500,1520),"suppress exposure settling");
        check(!LocalWakePolicy.shouldWake(true,true,true,1000,2000,4000),"discard old event");
        check(!LocalWakePolicy.shouldWake(true,true,true,1000,3000,2000),"discard future timestamp");
        check(TokenPolicy.valid("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789token"),"existing URL-safe token accepted");
        check(!TokenPolicy.valid("short"),"short token rejected");
        check(!TokenPolicy.valid("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789!"),"invalid token rejected");
        check(!TokenPolicy.valid(null),"missing token rejected");
        System.out.println("LocalWakePolicyTest passed");
    }
}
