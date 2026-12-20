package de.tabletmanager.client;

/** Keeps the desired visible brightness independent of the black-overlay state. */
final class BrightnessPolicy {
    private BrightnessPolicy() {}

    static int clampVisible(int percent) {
        return Math.max(1, Math.min(100, percent));
    }

    static float windowBrightness(int visiblePercent, boolean blanked) {
        // Equivalent to WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF:
        // request the lowest brightness available for this window, not hardware sleep.
        return blanked ? 0.0f : clampVisible(visiblePercent) / 100f;
    }
}
