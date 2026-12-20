package de.tabletmanager.client;

import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import java.util.List;

/** Local front-camera monitor. Camera operations run on a dedicated Looper. */
@SuppressWarnings("deprecation")
final class CameraMonitor {
    private static final long SAMPLE_MS=500L, STALE_MS=5000L;
    static final class Snapshot {
        final String status;
        final long at;
        final Integer brightness;
        final Boolean motion;
        Snapshot(String status) {this(status,-1,null,null);}
        Snapshot(String status,long at,Integer brightness,Boolean motion) {
            this.status=status;this.at=at;this.brightness=brightness;this.motion=motion;
        }
        boolean active() {return "active".equals(status);}
    }
    interface MotionListener { void onMotion(long eventAt); }
    private final MotionListener motionListener;
    private final HandlerThread thread=new HandlerThread("tablet-manager-camera");
    private final Handler worker;
    private volatile long generation;
    private volatile boolean desired;
    private volatile boolean closed;
    private volatile int sensitivity=50;
    private volatile Snapshot snapshot=new Snapshot("off");
    // All camera, texture and analyzer access is confined to the worker thread.
    private Camera camera;
    private SurfaceTexture texture;
    private FrameAnalyzer analyzer;
    private long lastSample=-1;

    CameraMonitor(MotionListener listener) {
        motionListener=listener;
        thread.start();
        worker=new Handler(thread.getLooper());
    }
    Snapshot snapshot() {
        Snapshot s=snapshot;
        if (s.active() && SystemClock.elapsedRealtime()-s.at>STALE_MS) return new Snapshot("noFrames");
        return s;
    }
    void configure(boolean enable,int value) {
        if (closed) return;
        int next=Math.max(1,Math.min(100,value));
        if (desired==enable && (!enable||sensitivity==next)) return;
        desired=enable; sensitivity=next;
        final long id=++generation;
        snapshot=new Snapshot(enable?"starting":"off");
        worker.post(()-> {
            if (id!=generation) return;
            release();
            if (enable && !closed) start(id,next);
        });
    }
    private boolean current(long id) {return desired && !closed && id==generation;}
    private void fail(long id,String error) {
        if (current(id)) snapshot=new Snapshot(error);
        release();
    }
    private void start(long id,int value) {
        if (!current(id)) return;
        try {
            int front=-1;
            Camera.CameraInfo info=new Camera.CameraInfo();
            for(int i=0;i<Camera.getNumberOfCameras();i++) {
                Camera.getCameraInfo(i,info);
                if(info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT) {front=i;break;}
            }
            if(front<0) {if(current(id))snapshot=new Snapshot("noFrontCamera");return;}
            camera=Camera.open(front);
            if(!current(id)) {release();return;}
            final Camera activeCamera=camera;
            Camera.Parameters params=camera.getParameters();
            List<Integer> formats=params.getSupportedPreviewFormats();
            if(formats!=null&&!formats.contains(ImageFormat.NV21)) {fail(id,"unsupportedFormat");return;}
            params.setPreviewFormat(ImageFormat.NV21);
            Camera.Size best=null;
            long score=Long.MAX_VALUE;
            List<Camera.Size> sizes=params.getSupportedPreviewSizes();
            if(sizes!=null)for(Camera.Size size:sizes) {
                if(size.width<24 || size.height<18 || size.width%2!=0 || size.height%2!=0 || (long)size.width*size.height>1280L*720) continue;
                long distance=Math.abs((long)size.width*size.height-320L*240);
                if(distance<score) {score=distance;best=size;}
            }
            if(best==null) {fail(id,"unsupportedSize");return;}
            params.setPreviewSize(best.width,best.height);
            // Prefer a supported low preview frame rate to reduce the tablet's load.
            List<int[]> ranges=params.getSupportedPreviewFpsRange();
            int[] slow=null;
            if(ranges!=null)for(int[] range:ranges)
                if(range!=null&&range.length==2&&range[1]>=5000&&(slow==null||range[1]<slow[1]||(range[1]==slow[1]&&range[0]<slow[0])))slow=range;
            if(slow!=null)params.setPreviewFpsRange(slow[0],slow[1]);
            try {camera.setParameters(params);}
            catch(RuntimeException e) {
                // Older OEM firmware may reject an FPS change. Retry with original FPS.
                params=camera.getParameters();
                params.setPreviewFormat(ImageFormat.NV21);
                params.setPreviewSize(best.width,best.height);
                camera.setParameters(params);
            }
            Camera.Parameters actual=camera.getParameters();
            Camera.Size size=actual.getPreviewSize();
            if(actual.getPreviewFormat()!=ImageFormat.NV21||size.width<24||size.height<18||(long)size.width*size.height>1280L*720) {fail(id,"unsupportedFormat");return;}
            final int width=size.width,height=size.height;
            int bytes=width*height*ImageFormat.getBitsPerPixel(ImageFormat.NV21)/8;
            analyzer=new FrameAnalyzer(value);
            lastSample=-1;
            texture=new SurfaceTexture(0);
            texture.setDefaultBufferSize(width,height);
            camera.setPreviewTexture(texture);
            camera.setErrorCallback((error,source)->{if(source==camera)fail(id,"cameraError");});
            camera.setPreviewCallbackWithBuffer((data,source)->{
                try {
                    if(source!=camera||!current(id))return;
                    long now=SystemClock.elapsedRealtime();
                    if(lastSample<0||now-lastSample>=SAMPLE_MS) {
                        lastSample=now;
                        FrameAnalyzer.Reading reading=analyzer.analyze(data,width,height,now);
                        if(reading==null) {snapshot=new Snapshot("invalidFrame");}
                        else if(reading.ready) {
                            snapshot=new Snapshot("active",now,reading.brightness,reading.motion);
                            // The held motion flag is for ioBroker polling; local wake uses
                            // a new frame-change event so stale motion cannot wake the display.
                            if(reading.detectedNow&&current(id)&&motionListener!=null)motionListener.onMotion(now);
                        }
                        else snapshot=new Snapshot("warmingUp",now,null,null);
                    }
                } catch(RuntimeException e) {if(current(id))snapshot=new Snapshot("cameraError");}
                finally {
                    if(data!=null&&source==camera&&current(id)) {
                        try {source.addCallbackBuffer(data);}catch(RuntimeException ignored){}
                    }
                }
            });
            camera.addCallbackBuffer(new byte[bytes]);
            camera.addCallbackBuffer(new byte[bytes]);
            camera.startPreview();
            // Report missing frames rather than leaving "starting" forever.
            worker.postDelayed(()->{
                if(current(id)&&camera==activeCamera) {
                    Snapshot s=snapshot();
                    if(!s.active()&&("starting".equals(s.status)||"warmingUp".equals(s.status)))snapshot=new Snapshot("noFrames");
                }
            },10000L);
        } catch(SecurityException e) {fail(id,"permissionRequired");}
        catch(Exception e) {fail(id,"cameraError");}
    }
    private void release() {
        Camera c=camera;camera=null;
        if(c!=null) {
            try {c.setPreviewCallbackWithBuffer(null);}catch(RuntimeException ignored){}
            try {c.stopPreview();}catch(RuntimeException ignored){}
            try {c.release();}catch(RuntimeException ignored){}
        }
        if(texture!=null) {
            try{texture.release();}catch(RuntimeException ignored){}
            texture=null;
        }
        if(analyzer!=null) {analyzer.clear();analyzer=null;}
        lastSample=-1;
    }
    void close() {close(null);}
    void close(Runnable released) {
        closed=true;desired=false;++generation;
        snapshot=new Snapshot("off");
        worker.post(()->{
            try{release();}finally{thread.quitSafely();if(released!=null)released.run();}
        });
    }
}
