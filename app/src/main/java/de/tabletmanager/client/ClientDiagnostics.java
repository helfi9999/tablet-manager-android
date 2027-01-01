package de.tabletmanager.client;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Records local diagnostics only; never records URLs, tokens, camera frames, HTTP bodies or exception messages. */
final class ClientDiagnostics {
    private static SharedPreferences prefs;
    private static boolean initialized;
    static synchronized void init(Context context){
        if(initialized)return;
        Context app=context.getApplicationContext();
        prefs=app.getSharedPreferences("tm-diagnostics",Context.MODE_PRIVATE);
        initialized=true;
        Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        if(previous!=null)Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            try{recordInternal("Uncaught "+error.getClass().getSimpleName()+location(error),true);}
            catch(Throwable ignored){}
            finally{previous.uncaughtException(thread,error);}
        });
        record("Process started");
        if(Build.VERSION.SDK_INT>=30) {
            try{
                ActivityManager am=(ActivityManager)app.getSystemService(Context.ACTIVITY_SERVICE);
                if(am!=null){
                    long seen=prefs.getLong("exitSeen",0);
                    long latest=seen;
                    for(ApplicationExitInfo info:am.getHistoricalProcessExitReasons(app.getPackageName(),0,3)){
                        if(info.getTimestamp()>seen){
                            record("Previous process exit "+timestamp(info.getTimestamp())
                                +" reason="+reason(info.getReason())+" status="+info.getStatus());
                            latest=Math.max(latest,info.getTimestamp());
                        }
                    }
                    prefs.edit().putLong("exitSeen",latest).apply();
                }
            }catch(RuntimeException ignored){record("Process exit history unavailable");}
        }
    }
    private static String location(Throwable error){
        for(StackTraceElement e:error.getStackTrace())
            if(e.getClassName().startsWith("de.tabletmanager.client."))
                return " at "+e.getClassName().substring("de.tabletmanager.client.".length())
                    +"."+e.getMethodName()+":"+e.getLineNumber();
        return "";
    }
    private static String reason(int reason){
        switch(reason){
            case 1:return "exit-self";
            case 2:return "signaled";
            case 3:return "low-memory";
            case 4:return "java-crash";
            case 5:return "native-crash";
            case 6:return "ANR";
            case 7:return "initialization-failure";
            case 8:return "permission-change";
            case 9:return "excessive-resource-usage";
            case 10:return "user-requested";
            case 11:return "user-stopped";
            case 12:return "dependency-died";
            case 13:return "other";
            default:return Integer.toString(reason);
        }
    }
    private static String timestamp(long t){
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT).format(new Date(t));
    }
    static void record(String event){recordInternal(event,false);}
    static void exception(String event,Throwable error){
        record(event+" "+error.getClass().getSimpleName()+location(error));
    }
    private static synchronized void recordInternal(String event,boolean sync){
        if(prefs==null)return;
        try{
            String next=DiagnosticPolicy.append(prefs.getString("history",""),timestamp(System.currentTimeMillis())+" "+event);
            SharedPreferences.Editor editor=prefs.edit().putString("history",next);
            if(sync)editor.commit();else editor.apply();
        }catch(RuntimeException ignored){}
    }
    static synchronized String history(){return prefs==null?"":prefs.getString("history","");}
    static synchronized void clear(){if(prefs!=null)prefs.edit().remove("history").apply();}
}
