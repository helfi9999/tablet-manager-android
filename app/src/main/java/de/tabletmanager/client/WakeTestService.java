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

/** Manual, time-limited screen-off camera compatibility test. No image storage or network. */
@SuppressWarnings("deprecation")
public final class WakeTestService extends Service {
    private static final String CHANNEL="tablet-manager-wake-test", STOP="stop";
    static final String RESULT="wakeTestResult";
    private static final int NOTICE=8766;
    private static boolean running;
    private static WakeTestService instance;
    private final Handler main=new Handler(Looper.getMainLooper());
    private CameraMonitor monitor;
    private PowerManager power;
    private PowerManager.WakeLock cpu,screen;
    private long started,offAt=-1,readyAt=-1,cameraLostAt=-1;
    private boolean finishing,stopped;
    static boolean running(){return running;}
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
        if(running)return false;
        running=true;
        Intent intent=new Intent(c,WakeTestService.class).putExtra("sensitivity",sensitivity);
        try{
            if(Build.VERSION.SDK_INT>=26)c.startForegroundService(intent);else c.startService(intent);
            return true;
        }catch(RuntimeException e){running=false;return false;}
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){
            finish("Test manuell beendet",false);
            return START_NOT_STICKY;
        }
        if(instance==this)return START_NOT_STICKY;
        instance=this;
        // Start only from the user's visible Activity. Never auto-restart or start at boot.
        try{
            if(Build.VERSION.SDK_INT>=30)startForeground(NOTICE,notice("Kamera wird vorbereitet …"),ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
            else startForeground(NOTICE,notice("Kamera wird vorbereitet …"));
            power=(PowerManager)getSystemService(POWER_SERVICE);
            if(intent==null||power==null||!notificationsAllowed(this)||!noSecureLock(this)
                ||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
                finish("Test nicht verfügbar: Kamera, Benachrichtigung oder Displaysperre prüfen",false);
                return START_NOT_STICKY;
            }
            cpu=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"TabletManager:WakeTestCPU");
            cpu.acquire(100000L);
            started=SystemClock.elapsedRealtime();
            monitor=new CameraMonitor(at->main.post(()->motion(at)));
            monitor.configure(true,intent.getIntExtra("sensitivity",50));
            main.post(tick);
        }catch(RuntimeException e){finish("Kameratest konnte nicht gestartet werden",false);}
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
        return b.setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("Tablet Manager: Aufwecktest")
            .setContentText(message).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Test stoppen",stop).build();
    }
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(finishing||monitor==null)return;
            long now=SystemClock.elapsedRealtime();
            boolean on=power.isInteractive();
            CameraMonitor.Snapshot s=monitor.snapshot();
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
    private void motion(long at){
        if(finishing||monitor==null||!monitor.snapshot().active())return;
        if(WakeTestPolicy.motionCanWake(offAt,at,SystemClock.elapsedRealtime(),power.isInteractive()))
            finish("Bewegung bei ausgeschaltetem Display erkannt",true);
    }
    private void finish(String reason,boolean wake){
        if(finishing)return;
        finishing=true;
        main.removeCallbacks(tick);
        if(wake&&power!=null&&!power.isInteractive()){
            try{
                screen=power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK|PowerManager.ACQUIRE_CAUSES_WAKEUP,"TabletManager:WakeTestScreen");
                screen.acquire(4000L);
            }catch(RuntimeException ignored){}
            main.postDelayed(()->complete(reason+(power.isInteractive()?" – Display eingeschaltet":" – Aufwecken fehlgeschlagen")),1800L);
        }else complete(reason);
    }
    private void complete(String result){
        getSharedPreferences(StartupPolicy.PREFS_NAME,MODE_PRIVATE).edit().putString(RESULT,result).apply();
        Toast.makeText(this,result,Toast.LENGTH_LONG).show();
        stopForeground(true);
        stopped=true;
        stopSelf();
    }
    @Override public void onDestroy(){
        main.removeCallbacksAndMessages(null);
        if(!stopped)getSharedPreferences(StartupPolicy.PREFS_NAME,MODE_PRIVATE).edit().putString(RESULT,"Test abgebrochen").apply();
        if(cpu!=null&&cpu.isHeld())cpu.release();
        if(screen!=null&&screen.isHeld())screen.release();
        if(monitor!=null){
            CameraMonitor closing=monitor;
            monitor=null;
            closing.close(()->new Handler(Looper.getMainLooper()).post(()->{instance=null;running=false;}));
        }else{instance=null;running=false;}
        super.onDestroy();
    }
}
