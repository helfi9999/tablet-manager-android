package de.tabletmanager.client;

public final class BrightnessPolicyTest {
    private static void equal(float expected, float actual, String message) {
        if (Float.compare(expected, actual) != 0) throw new AssertionError(message + ": " + actual);
    }
    public static void main(String[] args) {
        equal(0.60f, BrightnessPolicy.windowBrightness(60, false), "normal visible brightness");
        equal(0.0f, BrightnessPolicy.windowBrightness(60, true), "blanking requests Android minimum");
        equal(0.60f, BrightnessPolicy.windowBrightness(60, false), "restore original target after wake");
        equal(0.0f, BrightnessPolicy.windowBrightness(100, true), "brightness changes cannot brighten the blank overlay");
        equal(0.85f, BrightnessPolicy.windowBrightness(85, false), "wake restores latest target from automation");
        equal(0.01f, BrightnessPolicy.windowBrightness(0, false), "minimum visible brightness is preserved");
        equal(1.0f, BrightnessPolicy.windowBrightness(200, false), "maximum visible brightness is clamped");
        equal(0.0f, BrightnessPolicy.windowBrightness(1, true), "blank uses true minimum even at one percent");
        equal(0.0f, BrightnessPolicy.windowBrightness(50, true), "focus reapplication while blanked stays dim");
        System.out.println("BrightnessPolicyTest passed");
    }
}
