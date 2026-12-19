package de.tabletmanager.client;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

/** Boot only after the user is unlocked; no background camera, service, or lock bypass. */
public final class BootReceiver extends BroadcastReceiver {
    static final int NOTIFICATION_ID=8765;
    private static final String CHANNEL="tablet-manager-start";

    @Override public void onReceive(Context context,Intent intent) {
        SharedPreferences prefs=context.getSharedPreferences(StartupPolicy.PREFS_NAME,Context.MODE_PRIVATE);
        if(intent==null||!StartupPolicy.shouldHandle(intent.getAction(),prefs.getBoolean(StartupPolicy.AUTO_START,false)))return;
        Intent launch=new Intent(context,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(StartupPolicy.FROM_BOOT,true);
        // The notification is a harmless fallback when firmware suppresses direct startup.
        // On Android 10+ use only the user-tappable notification, not background activity launch.
        try {notifyStart(context,launch);}catch(RuntimeException ignored){}
        if(StartupPolicy.directLaunch(Build.VERSION.SDK_INT)) {
            try {context.startActivity(launch);}catch(RuntimeException ignored){}
        }
    }

    static boolean notificationsAllowed(Context context) {
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(manager==null||!manager.areNotificationsEnabled())return false;
        if(Build.VERSION.SDK_INT>=26) {
            NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
            if(channel!=null&&channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;
        }
        return true;
    }

    private static void notifyStart(Context context,Intent launch) {
        if(!notificationsAllowed(context))return;
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        PendingIntent open=PendingIntent.getActivity(context,0,launch,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder;
        if(Build.VERSION.SDK_INT>=26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Tablet Manager Start",NotificationManager.IMPORTANCE_DEFAULT));
            builder=new Notification.Builder(context,CHANNEL);
        } else builder=new Notification.Builder(context);
        manager.notify(NOTIFICATION_ID,builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Tablet Manager starten")
            .setContentText("Antippen, um deine VIS zu öffnen.")
            .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_STATUS)
            .build());
    }

    static void cancelNotification(Context context) {
        NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if(manager!=null)manager.cancel(NOTIFICATION_ID);
    }
}
