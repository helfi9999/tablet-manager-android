package de.tabletmanager.client;

/** Bounded diagnostic history; export is separately authorized. Callers must never include user settings or payloads. */
final class DiagnosticPolicy {
    static final int MAX_LINES=300, MAX_LINE=220;
    static final String REMOTE_ALLOWED="diagnosticsRemoteAllowed";
    static boolean canReadRemotely(boolean apiActive,boolean localGrant){
        return apiActive&&localGrant;
    }
    static String append(String history,String line){
        String safe=line.replace('\n',' ').replace('\r',' ');
        if(safe.length()>MAX_LINE)safe=safe.substring(0,MAX_LINE);
        String[] old=history.isEmpty()?new String[0]:history.split("\n");
        StringBuilder next=new StringBuilder();
        for(int i=Math.max(0,old.length-MAX_LINES+1);i<old.length;i++)
            next.append(old[i]).append('\n');
        return next.append(safe).toString();
    }
    static boolean setupFresh(long started,long now){
        return started>=0&&now>=started&&now-started<10000L;
    }
    static boolean clientHealthy(long startedNanos,long nowNanos) {
        return startedNanos==0||nowNanos-startedNanos<15000000000L;
    }
}
