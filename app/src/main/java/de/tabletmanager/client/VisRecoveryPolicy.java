package de.tabletmanager.client;

import java.net.URI;
import java.util.Objects;

/**
 * Foreground-only, event-driven recovery of the configured VIS runtime.
 * No browser/backend credentials, no arbitrary URL probes; reload only after
 * an observed outage or an eligible physical screen-off cycle.
 * All mutable policy methods are called from the UI thread.
 */
final class VisRecoveryPolicy {
    static final String ENABLED="visRecoveryEnabled";
    static final long PROBE_INTERVAL_MS=10000L, MIN_RELOAD_INTERVAL_MS=30000L;
    static final long WAKE_REFRESH_MIN_SLEEP_MS=60000L;
    enum Result { AVAILABLE, UNAVAILABLE, BLOCKED }

    private boolean enabled, pending, pageBlocked;
    private String endpoint, target;
    private long nextReloadAllowed;
    private long lastReload;
    private long physicalSleepAt=-1L;
    private int generation, failedProbes;
    private String status="off";

    // Match VIS/Vis-2 runtime documents only; never probe editors or arbitrary action URLs.
    // Normalize directory and index.html to the same endpoint, dropping query and fragment.
    static String endpoint(String value) {
        if(value==null||value.isEmpty()||value.length()>4096)return null;
        try {
            URI u=new URI(value);
            String scheme=u.getScheme(),host=u.getHost(),path=u.getRawPath();
            if(scheme==null||host==null||u.getRawUserInfo()!=null||
                !("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)))return null;
            if(path==null||!path.matches(".*/vis(?:-2)?/(?:index\\.html)?"))return null;
            // Do not allow traversal or percent-encoded path segments in a check URL.
            if(path.contains("%")||!u.normalize().getRawPath().equals(path))return null;
            if(path.endsWith("/"))path+="index.html";
            int port=u.getPort();
            if(port==0||port>65535)return null;
            if(port==-1)port="https".equalsIgnoreCase(scheme)?443:80;
            return new URI(scheme.toLowerCase(java.util.Locale.ROOT),null,
                host.toLowerCase(java.util.Locale.ROOT),port,path,null,null).toASCIIString();
        } catch(Exception e){return null;}
    }

    static Result httpResult(int code) {
        if(code>=200&&code<300)return Result.AVAILABLE;
        // A temporary missing runtime (e.g. service startup) can recover, too.
        if(code==404||code==408||code==429||code>=500||code<100)return Result.UNAVAILABLE;
        // Don't automatically follow redirects, log in, or retry certificate/auth failures.
        return Result.BLOCKED;
    }

    void reset(boolean enabled,String start,String current) {
        this.enabled=enabled;
        endpoint=enabled?endpoint(start):null;
        target=null;
        pending=false;
        pageBlocked=false;
        nextReloadAllowed=0;
        physicalSleepAt=-1L;
        failedProbes=0;
        generation++;
        status=enabled?"idle":"off";
        observe(current);
    }

    void observe(String url) {
        if(!enabled)return;
        if((pending||"reloading".equals(status))&&fragmentMissing(url))return;
        // Internal Android error pages are not VIS destinations. Keep the requested VIS
        // URL if its main-frame load failed; never replace it with chrome-error/about:blank.
        if(url==null||url.isEmpty()||url.startsWith("chrome-error:")||url.startsWith("about:"))return;
        if(endpoint!=null&&endpoint.equals(endpoint(url))) {
            if(target==null) {
                generation++;
                failedProbes=0;
                status="checking";
            } else if(!sameDocument(url)) {
                // A new VIS project in the same runtime must not use a previous probe result.
                generation++;
                failedProbes=0;
                physicalSleepAt=-1L;
                if(pageBlocked){pageBlocked=false;status="checking";}
            }
            target=url;
        } else if(target!=null) {
            // A deliberate navigation away from the configured VIS cancels old recovery.
            generation++;
            target=null;
            physicalSleepAt=-1L;
            failedProbes=0;
            pending=false;
            pageBlocked=false;
            status="idle";
        }
    }

    // Android main-frame callbacks sometimes omit the fragment. The actual history/
    // current URL normally contains it. Preserve it across error-page transitions.
    void pageStarted(String url) {
        if(fragmentMissing(url))return;
        observe(url);
    }

    void observeCurrent(String url) {
        if((pending||"reloading".equals(status))&&fragmentMissing(url))return;
        observe(url);
    }

    private boolean fragmentMissing(String url) {
        if(!sameDocument(url))return false;
        try {return new URI(target).getRawFragment()!=null&&new URI(url).getRawFragment()==null;}
        catch(Exception e){return false;}
    }

    private boolean sameDocument(String url) {
        if(target==null||endpoint==null||!endpoint.equals(endpoint(url)))return false;
        try {
            return Objects.equals(new URI(target).getRawQuery(),new URI(url).getRawQuery());
        }catch(Exception e){return false;}
    }

    void mainError(String url,Result result) {
        if(!sameDocument(url))return;
        // Invalidate a health probe that was already running before this new page error.
        generation++;
        if(result==Result.BLOCKED) {
            pageBlocked=true;
            pending=false;
            status="blocked";
        } else if(result==Result.UNAVAILABLE&&!pageBlocked) {
            pending=true;
            status="serverUnavailable";
        }
    }

    void wifiLost() {
        if(!active()||pageBlocked)return;
        pending=true;
        status="waitingWifi";
    }

    // Called only when Android is non-interactive during our armed display-off cycle.
    // Remember the first observation: onPause and onStop can both report the same sleep.
    void physicalSleepStarted(long elapsed) {
        if(active()&&!pageBlocked&&physicalSleepAt<0)physicalSleepAt=elapsed;
    }

    // Consume this cycle once; an ordinary resume or a short screen-off cycle does not
    // cause a new reload. Even a healthy HTTP probe cannot prove VIS widgets are fresh.
    // The usual probe, blocked-page guard and reload cooldown still gate the reload.
    // Return the measured sleep duration for diagnostics, or -1 if not scheduled.
    long physicalWake(long elapsed) {
        long started=physicalSleepAt;
        physicalSleepAt=-1L;
        if(started<0||elapsed<started||!active()||pageBlocked)return -1L;
        long duration=elapsed-started;
        if(duration<WAKE_REFRESH_MIN_SLEEP_MS)return -1L;
        invalidateProbe();
        pending=true;
        status="checking";
        return duration;
    }

    // True exactly when the caller should issue a reload of the latest target.
    boolean checked(Result result,long elapsed,long wallTime) {
        if(!active())return false;
        if(pageBlocked) {status="blocked";return false;}
        if(result==Result.UNAVAILABLE) {
            if(pending||++failedProbes>=2){pending=true;status="serverUnavailable";}
            return false;
        }
        failedProbes=0;
        if(result==Result.BLOCKED) {status="blocked";return false;}
        if(pending&&elapsed>=nextReloadAllowed) {
            pending=false;
            status="reloading";
            lastReload=wallTime;
            nextReloadAllowed=elapsed+MIN_RELOAD_INTERVAL_MS;
            return true;
        }
        status=pending?"waitingRetry":"reachable";
        return false;
    }

    void invalidateProbe(){generation++;failedProbes=0;}
    boolean active(){return enabled&&target!=null&&endpoint!=null;}
    boolean enabled(){return enabled;}
    boolean pending(){return pending;}
    String endpoint(){return active()?endpoint:null;}
    String target(){return active()?target:null;}
    String status(){return status;}
    long lastReload(){return lastReload;}
    int generation(){return generation;}
}
