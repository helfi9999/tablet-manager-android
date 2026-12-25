package de.tabletmanager.client;

/** Main-thread state for bounded, local REST checks and recovery.
 * A local probe cannot prove reachability from the LAN. An idle rebind is a
 * separate fallback, enabled only after a real authenticated status request.
 */
final class RestRecoveryPolicy {
    static final long PROBE_INTERVAL_MS=60000L, STATUS_IDLE_MS=300000L, IDLE_RETRY_MS=900000L;
    private static final long REGULAR_POLL_MS=120000L;
    private long lastStatus=-1, lastBind=-1, nextProbe=0;
    private int failures;
    private boolean probing, regularStatus, idleRetried;
    private String probeState="pending";

    void authenticatedStatus(long now){
        regularStatus=lastStatus>=0&&now>=lastStatus&&now-lastStatus<=REGULAR_POLL_MS;
        lastStatus=now;
        idleRetried=false;
    }
    long statusAgeSeconds(long now){return lastStatus<0?-1:Math.max(0,now-lastStatus)/1000L;}
    boolean idleRebindDue(long now){
        return regularStatus&&lastStatus>=0&&lastBind>=0
            &&now-Math.max(lastStatus,lastBind)>=(idleRetried?IDLE_RETRY_MS:STATUS_IDLE_MS);
    }
    void idleRebindStarted(){idleRetried=true;}
    void bound(long now){
        lastBind=now;
        nextProbe=now;
        failures=0;
        probing=false;
        probeState="pending";
    }
    boolean beginProbe(long now){
        if(probing||now<nextProbe||failures>=2)return false;
        probing=true;
        nextProbe=now+PROBE_INTERVAL_MS;
        return true;
    }
    void finishProbe(boolean success){
        if(!probing)return;
        probing=false;
        failures=success?0:failures+1;
        probeState=success?"ok":"failed-"+failures;
    }
    boolean failed(){return failures>=2;}
    String probeState(){return probeState;}
    void closed(boolean preserveStatus){
        if(!preserveStatus){lastStatus=-1;regularStatus=false;idleRetried=false;}
        lastBind=-1;
        nextProbe=0;
        failures=0;
        probing=false;
        probeState="stopped";
    }
}
