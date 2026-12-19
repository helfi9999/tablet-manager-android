package de.tabletmanager.client;

/** Foreground black-overlay wake policy; never changes the hardware display state. */
final class LocalWakePolicy {
    // Suppress the brief exposure change when the app first dims its screen.
    private static final long AFTER_BLANK_MS=750L;
    private static final long MAX_EVENT_AGE_MS=1500L;
    static boolean shouldWake(boolean enabled,boolean resumed,boolean blanked,long blankedAt,long eventAt,long now) {
        return enabled&&resumed&&blanked&&blankedAt>=0&&eventAt>=blankedAt&&
            eventAt-blankedAt>=AFTER_BLANK_MS&&eventAt<=now&&now-eventAt<=MAX_EVENT_AGE_MS;
    }
}
