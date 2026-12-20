package de.tabletmanager.client;

/** Bounded, explicitly initiated compatibility test; not an ongoing sleep mode. */
final class WakeTestPolicy {
    static final long PREPARE_MS=20000L, SLEEP_MS=45000L, SETTLE_MS=2500L;
    static boolean motionCanWake(long offAt,long eventAt,long now,boolean interactive) {
        return !interactive&&offAt>=0&&eventAt>=offAt&&eventAt-offAt>=SETTLE_MS
            &&eventAt-offAt<SLEEP_MS&&eventAt<=now&&now-eventAt<=1500L;
    }
}
