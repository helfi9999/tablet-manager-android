package de.tabletmanager.client;

import android.Manifest;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.widget.Toast;
import java.lang.ref.WeakReference;

/** User-enabled camera wake cycles and manual test. No image storage or network. */
@SuppressWarnings("deprecation")
public final class WakeTestService extends Service {
    private static final String CHANNEL="tablet-manager-wake-test", STOP="stop";
    static final String RESULT="wakeTestResult";
    private static final int NOTICE=8766;
    private static boolean running;
    private static WakeTestService instance;
    private static WeakReference<MainActivity> autoOwner=new WeakReference<>(null);
    private boolean automatic,autoNotified;
    private long timeout,awayAt=-1;
    private final Handler main=new Handler(Looper.getMainLooper());
    private CameraMonitor monitor;
    private PowerManager power;
    private PowerManager.WakeLock cpu,screen;
    private long started,offAt=-1,readyAt=-1,cameraLostAt=-1;
    private boolean finishing,stopped;
    static boolean running(){return running;}
    static boolean automaticFor(MainActivity activity){return running&&autoOwner.get()==activity;}
    static boolean launchAutomatic(MainActivity activity,int sensitivity,long timeout){
        if(running)return false;
        autoOwner=new WeakReference<>(activity);
        if(launchInternal(activity,sensitivity,true,timeout))return true;
        autoOwner.clear();
        return false;
    }
    static void endAutomatic(MainActivity activity,boolean wake){
        if(!automaticFor(activity))return;
        if(instance!=null&&instance.automatic)instance.finish("Display eingeblendet",wake,false);
        else autoOwner.clear(); // Cancel an in-flight start.
    }
    static CameraMonitor.Snapshot snapshot(){
        return instance!=null&&instance.monitor!=null?instance.monitor.snapshot():new CameraMonitor.Snapshot("wakeTestStarting");
    }
    static boolean notificationsAllowed(Context c){
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager n=(NotificationManager)c.getSystemService(NOTIFICATION_SERVICE);
        if(n==null||!n.areNotificationsEnabled())return false;
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel ch=n.getNotificationChannel(CHANNEL);
            if(ch!=null&&ch.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        }
        return true;
    }
    static boolean noSecureLock(Context c){
        KeyguardManager k=(KeyguardManager)c.getSystemService(KEYGUARD_SERVICE);
        return k!=null&&!k.isDeviceSecure()&&!k.isKeyguardLocked();
    }
    static boolean launch(Context c,int sensitivity){
        return launchInternal(c,sensitivity,false,0);
    }
    private static boolean launchInternal(Context c,int sensitivity,boolean auto,long timeout){
        if(running)return false;
        running=true;
        Intent intent=new Intent(c,WakeTestService.class).putExtra("sensitivity",sensitivity)
            .putExtra("automatic",auto).putExtra("timeout",timeout);
        try{
            if(Build.VERSION.SDK_INT>=26)c.startForegroundService(intent);else c.startService(intent);
            return true;
        }catch(RuntimeException e){running=false;return false;}
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){
            finish(automatic?"Kamera-Aufwecken manuell beendet":"Test manuell beendet",automatic,automatic);
            return START_NOT_STICKY;
        }
        if(instance==this)return START_NOT_STICKY;
        instance=this;
        automatic=intent!=null&&intent.getBooleanExtra("automatic",false);
        ClientDiagnostics.record("Camera foreground service starting; automatic="+automatic);
        timeout=intent==null?0:intent.getLongExtra("timeout",0);
        // Start only from the user's visible Activity. Never auto-restart or start at boot.
        try{
            if(Build.VERSION.SDK_INT>=30)startForeground(NOTICE,notice("Kamera wird vorbereitet …"),ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
            else startForeground(NOTICE,notice("Kamera wird vorbereitet …"));
            power=(PowerManager)getSystemService(POWER_SERVICE);
            if(intent==null||power==null||!notificationsAllowed(this)||!noSecureLock(this)
                ||(automatic&&(autoOwner.get()==null||!AutoSleepPolicy.validTimeout(timeout)))
                ||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
                finish("Kamera-Aufwecken nicht verfügbar: Einstellungen prüfen",false,automatic);
                return START_NOT_STICKY;
            }
            cpu=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"TabletManager:WakeTestCPU");
            cpu.acquire(automatic?AutoSleepPolicy.MAX_SLEEP_MS+timeout+60000L:100000L);
            started=SystemClock.elapsedRealtime();
            monitor=new CameraMonitor(at->main.post(()->motion(at)));
            monitor.configure(true,intent.getIntExtra("sensitivity",50));
            main.post(tick);
        }catch(RuntimeException e){
            ClientDiagnostics.exception("Camera foreground service startup failed",e);
            finish("Kameradienst konnte nicht gestartet werden",false,automatic);
        }
        return START_NOT_STICKY;
    }
    private Notification notice(String message){
        NotificationManager n=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if(Build.VERSION.SDK_INT>=26){
            n.createNotificationChannel(new NotificationChannel(CHANNEL,"Tablet Manager Kameratest",NotificationManager.IMPORTANCE_LOW));
            b=new Notification.Builder(this,CHANNEL);
        }else b=new Notification.Builder(this);
        PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,WakeTestService.class).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return b.setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(automatic?"Tablet Manager: Kamera-Aufwecken":"Tablet Manager: Aufwecktest")
            .setContentText(message).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,automatic?"Aufwecken stoppen":"Test stoppen",stop).build();
    }
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            try{check();}
            catch(RuntimeException e){
                ClientDiagnostics.exception("Camera foreground service check failed",e);
                if(!finishing)finish("Kameradienst-Fehler",automatic&&power!=null&&!power.isInteractive(),automatic);
                else stopSelf();
            }
        }
        private void check(){
            if(finishing||monitor==null)return;
            long now=SystemClock.elapsedRealtime();
            boolean on=power.isInteractive();
            CameraMonitor.Snapshot s=monitor.snapshot();
            if(automatic){
                automaticTick(now,on,s);
                if(!finishing)main.postDelayed(this,500L);
                return;
            }
            if(offAt<0){
                if(!on){
                    if(readyAt<0){finish("Display zu früh ausgeschaltet; bitte erneut testen",true);return;}
                    offAt=now;
                }else if(readyAt<0&&s.active()){
                    readyAt=now;
                    String prompt="Bereit: jetzt Ein-/Aus-Taste drücken und 5 Sekunden warten";
                    Toast.makeText(WakeTestService.this,prompt,Toast.LENGTH_LONG).show();
                    ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTICE,notice(prompt));
                }else if(now-started>=WakeTestPolicy.PREPARE_MS){
                    finish(readyAt<0?"Keine Kamerabilder verfügbar: "+s.status:"Keine Display-Abschaltung im Testzeitraum",false);return;
                }
            }else{
                if(on){finish("Display manuell wieder eingeschaltet; kein bestätigtes Kamera-Aufwecken",false);return;}
                if(!s.active()){
                    if(cameraLostAt<0)cameraLostAt=now;
                    if(now-cameraLostAt>=3000L){finish("Kamera liefert bei ausgeschaltetem Display keine Bilder: "+s.status,true);return;}
                }else cameraLostAt=-1;
                if(now-offAt>=WakeTestPolicy.SLEEP_MS){finish("Zeitlimit erreicht; keine Bewegung erkannt",true);return;}
            }
            main.postDelayed(this,500L);
        }
    };
    private void automaticTick(long now,boolean on,CameraMonitor.Snapshot s){
        MainActivity owner=autoOwner.get();
        if(owner==null||!owner.autoSleepStillRequested()){
            finish("Display-Aus beendet",false,false);return;
        }
        KeyguardManager keyguard=(KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        if(keyguard==null||keyguard.isDeviceSecure()||!notificationsAllowed(this)
            ||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            finish("Display-Aus beendet: Berechtigung oder Sperre geändert",!on,true);return;
        }
        if(on&&!owner.autoSleepForeground()){
            if(awayAt<0)awayAt=now;
            if(now-awayAt>=AutoSleepPolicy.PAUSE_GRACE_MS){
                finish("App verlassen – Kamera-Aufwecken beendet",false,false);return;
            }
        }else awayAt=-1;
        if(readyAt<0){
            if(!on){finish("Display vor Kamerabereitschaft aus",true,true);return;}
            if(s.active()&&owner.autoSleepReady()){
                readyAt=now;
                ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTICE,
                    notice("Kamera aktiv, Display darf automatisch ausgehen"));
            }else if(now-started>=WakeTestPolicy.PREPARE_MS){
                finish("Kamera nicht bereit: "+s.status,false,true);
            }
            return;
        }
        if(!on&&offAt<0){
            offAt=now;
            ClientDiagnostics.record("Auto sleep: physical display off");
        }
        if(on&&offAt>=0){finish("Display wieder eingeschaltet",false,false);return;}
        if(!s.active()){
            if(cameraLostAt<0)cameraLostAt=now;
            if(now-cameraLostAt>=3000L){finish("Kamera liefert keine Bilder: "+s.status,!on,true);return;}
        }else cameraLostAt=-1;
        if(offAt<0&&now>=AutoSleepPolicy.offDeadline(readyAt,timeout)){
            finish("Display ging nicht aus – Android-Bildschirmtimeout prüfen",false,true);return;
        }
        if(offAt>=0&&now-offAt>=AutoSleepPolicy.MAX_SLEEP_MS)
            finish("Sicherheitslimit erreicht (12 Stunden)",true,false);
    }
    private void motion(long at){
        if(finishing||monitor==null||!monitor.snapshot().active())return;
        long now=SystemClock.elapsedRealtime();
        if(automatic){
            boolean interactive=power.isInteractive();
            // The first screen-off frame may arrive before the polling tick.
            if(!interactive&&offAt<0)return;
            long since=offAt>=0?offAt:readyAt;
            if(AutoSleepPolicy.freshMotion(since,at,now))
                finish("Kamerabewegung erkannt",!interactive,false);
        }else if(WakeTestPolicy.motionCanWake(offAt,at,now,power.isInteractive()))
            finish("Bewegung bei ausgeschaltetem Display erkannt",true);
    }
    private void finish(String reason,boolean wake){finish(reason,wake,false);}
    private void finish(String reason,boolean wake,boolean failure){
        if(finishing)return;
        finishing=true;
        ClientDiagnostics.record("Camera foreground service ending; wake="+wake+" failure="+failure);
        main.removeCallbacks(tick);
        if(automatic){
            MainActivity owner=autoOwner.get();
            try{if(owner!=null)owner.autoSleepFinished(reason,failure);}
            catch(RuntimeException e){ClientDiagnostics.exception("Auto sleep finish callback failed",e);}
            autoNotified=true;
        }
        if(wake&&power!=null&&!power.isInteractive()){
            try{
                screen=power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK|PowerManager.ACQUIRE_CAUSES_WAKEUP,"TabletManager:WakeTestScreen");
                screen.acquire(4000L);
            }catch(RuntimeException ignored){}
            main.postDelayed(()->{
                boolean woke=power.isInteractive();
                String result=reason+(woke?" – Display eingeschaltet":" – Aufwecken fehlgeschlagen");
                MainActivity owner=autoOwner.get();
                try{if(automatic&&owner!=null)owner.autoSleepWakeResult(result,woke);}
                finally{complete(result);}
            },1800L);
        }else complete(reason);
    }
    private void complete(String result){
        try{
            if(!automatic)getSharedPreferences(StartupPolicy.PREFS_NAME,MODE_PRIVATE).edit().putString(RESULT,result).apply();
            if(!automatic||!result.equals("Display eingeblendet"))Toast.makeText(this,result,Toast.LENGTH_LONG).show();
        }finally{
            try{stopForeground(true);}
            finally{stopped=true;stopSelf();}
        }
    }
    @Override public void onDestroy(){
        main.removeCallbacksAndMessages(null);
        ClientDiagnostics.record("Camera foreground service destroyed; normal="+stopped);
        if(automatic&&!autoNotified){
            MainActivity owner=autoOwner.get();
            try{if(owner!=null)owner.autoSleepFinished("Kameradienst beendet",true);}
            catch(RuntimeException e){ClientDiagnostics.exception("Auto sleep destroy callback failed",e);}
        }
        if(!automatic&&!stopped)getSharedPreferences(StartupPolicy.PREFS_NAME,MODE_PRIVATE).edit().putString(RESULT,"Test abgebrochen").apply();
        if(cpu!=null&&cpu.isHeld())cpu.release();
        if(screen!=null&&screen.isHeld())screen.release();
        if(monitor!=null){
            CameraMonitor closing=monitor;
            monitor=null;
            closing.close(()->new Handler(Looper.getMainLooper()).post(()->{instance=null;running=false;autoOwner.clear();}));
        }else{instance=null;running=false;autoOwner.clear();}
        super.onDestroy();
    }
}
