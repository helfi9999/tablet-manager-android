package de.tabletmanager.client;

public final class WakeTestPolicyTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        check(WakeTestPolicy.motionCanWake(1000,4000,4100,false));
        check(!WakeTestPolicy.motionCanWake(-1,4000,4100,false));
        check(!WakeTestPolicy.motionCanWake(1000,4000,4100,true));
        check(!WakeTestPolicy.motionCanWake(1000,2000,2100,false));
        check(!WakeTestPolicy.motionCanWake(1000,4000,6000,false));
        check(!WakeTestPolicy.motionCanWake(1000,4000,3900,false));
        check(!WakeTestPolicy.motionCanWake(1000,46000,46000,false));
        System.out.println("WakeTestPolicyTest passed");
    }
}
