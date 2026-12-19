package de.tabletmanager.client;

import java.util.Arrays;

/**
 * Numeric analysis of the luminance plane of an NV21 preview frame.
 * No bitmap, JPEG, video, audio, face recognition, or persistent frame storage.
 */
final class FrameAnalyzer {
    private static final int COLS = 24, ROWS = 18, COUNT = COLS * ROWS;
    private static final long WARMUP_MS = 3000L, MOTION_HOLD_MS = 15000L;
    private final int sensitivity;
    private final int[] previous = new int[COUNT];
    private final int[] samples = new int[COUNT];
    private long started = -1, lastMotion = -1;
    private double smooth = -1;
    private boolean havePrevious;

    static final class Reading {
        final int brightness;
        final boolean motion;
        final boolean ready;
        final boolean detectedNow;
        Reading(int brightness, boolean motion, boolean ready, boolean detectedNow) {
            this.brightness=brightness; this.motion=motion; this.ready=ready; this.detectedNow=detectedNow;
        }
    }

    FrameAnalyzer(int sensitivity) {
        this.sensitivity=Math.max(1,Math.min(100,sensitivity));
    }

    Reading analyze(byte[] nv21,int width,int height,long now) {
        if (nv21==null || width<COLS || height<ROWS || (long)width*height>nv21.length || now<0)
            return null;
        if (started<0) started=now;
        long total=0, previousTotal=0;
        int idx=0;
        // A sparse 24 x 18 numeric grid, only in RAM, not an image or a video recording.
        for(int y=0;y<ROWS;y++) {
            int py=(int)(((long)(2*y+1)*height)/(2*ROWS));
            for(int x=0;x<COLS;x++) {
                int px=(int)(((long)(2*x+1)*width)/(2*COLS));
                int v=nv21[py*width+px] & 0xff;
                samples[idx]=v;
                total+=v;
                previousTotal+=previous[idx];
                idx++;
            }
        }
        double mean=(double)total/COUNT;
        // Camera-relative scene brightness (not calibrated illuminance in lux).
        double level=Math.max(0,Math.min(100,(mean-16)*100/219));
        smooth=smooth<0?level:0.72*smooth+0.28*level;
        boolean ready=now-started>=WARMUP_MS && havePrevious;
        boolean detectedNow=false;
        if (ready) {
            // Discount global exposure shifts; localized spatial changes indicate motion.
            double shift=(double)(total-previousTotal)/COUNT;
            int pixelThreshold=32-(sensitivity*20/100);
            double fraction=0.28-sensitivity*0.002;
            int changed=0;
            for(int i=0;i<COUNT;i++)
                if(Math.abs(samples[i]-previous[i]-shift)>=pixelThreshold) changed++;
            if (changed>=(int)Math.ceil(COUNT*fraction)) { lastMotion=now; detectedNow=true; }
        }
        System.arraycopy(samples,0,previous,0,COUNT);
        havePrevious=true;
        return new Reading((int)Math.round(smooth),ready&&lastMotion>=0&&now-lastMotion<=MOTION_HOLD_MS,ready,detectedNow);
    }
    void clear() {
        Arrays.fill(previous,0);
        Arrays.fill(samples,0);
        started=-1; lastMotion=-1; smooth=-1; havePrevious=false;
    }
}
