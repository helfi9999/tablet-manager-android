package de.tabletmanager.client;

import java.util.Arrays;

public final class FrameAnalyzerTest {
    private static void check(boolean value,String message) {
        if(!value)throw new AssertionError(message);
    }
    private static byte[] uniform(int y) {
        byte[] image=new byte[320*240*3/2];
        Arrays.fill(image,0,320*240,(byte)y);
        return image;
    }
    public static void main(String[] args) {
        FrameAnalyzer a=new FrameAnalyzer(50);
        byte[] base=uniform(55);
        check(!a.analyze(base,320,240,0).ready,"warm-up required");
        FrameAnalyzer.Reading initial=a.analyze(base,320,240,3000);
        check(initial.ready&&!initial.motion,"stationary frame");
        check(initial.brightness>=17&&initial.brightness<=19,"relative brightness");
        byte[] brighter=uniform(105);
        check(!a.analyze(brighter,320,240,3500).motion,"uniform exposure change is not motion");
        byte[] moved=brighter.clone();
        for(int y=0;y<240;y++)for(int x=0;x<100;x++)moved[y*320+x]=(byte)215;
        check(a.analyze(moved,320,240,4000).detectedNow,"localized change triggers fresh motion");
        FrameAnalyzer.Reading held=a.analyze(moved,320,240,10000);
        check(held.motion&&!held.detectedNow,"held motion is not a new local wake event");
        check(!a.analyze(moved,320,240,20000).motion,"hold expires");
        check(a.analyze(new byte[5],320,240,21000)==null,"invalid frame rejected");
        a.clear();
        check(!a.analyze(base,320,240,22000).ready,"clearing resets warm-up");
        System.out.println("FrameAnalyzerTest passed");
    }
}
