package de.tabletmanager.client;

import java.util.regex.Pattern;

/** Only public releases of this project and their signed APK asset are eligible. */
final class UpdatePolicy {
    static final String REPOSITORY = "helfi9999/tablet-manager-android";
    static final String API_URL = "https://api.github.com/repos/" + REPOSITORY + "/releases?per_page=30";
    static final String REPO_URL = "https://github.com/" + REPOSITORY;
    static final String TAG_PREFIX = "client-v";
    static final String APK_NAME = "Tablet-Manager-Client.apk";
    static final long DAILY_MS = 24L * 60L * 60L * 1000L;
    private static final String PART = "(?:0|[1-9][0-9]{0,8})";
    private static final Pattern VERSION = Pattern.compile(PART+"\\."+PART+"\\."+PART);

    static boolean validVersion(String v) {
        return v != null && VERSION.matcher(v).matches();
    }
    static int compare(String a, String b) {
        if(!validVersion(a)||!validVersion(b))throw new IllegalArgumentException("Invalid client version");
        String[] x=a.split("\\."), y=b.split("\\.");
        for(int i=0;i<3;i++) {
            int c=Integer.compare(Integer.parseInt(x[i]),Integer.parseInt(y[i]));
            if(c!=0)return c;
        }
        return 0;
    }
    static String downloadUrl(String version) {
        if(!validVersion(version))throw new IllegalArgumentException("Invalid client version");
        return REPO_URL+"/releases/download/"+TAG_PREFIX+version+"/"+APK_NAME;
    }
    static String releaseVersion(String tag, String filename, String url, String state,
                                 long size, boolean draft, boolean prerelease) {
        if(draft||prerelease||tag==null||!tag.startsWith(TAG_PREFIX)||!APK_NAME.equals(filename)||
                !"uploaded".equals(state)||size<=0)return null;
        String version=tag.substring(TAG_PREFIX.length());
        return validVersion(version)&&downloadUrl(version).equals(url)?version:null;
    }
    static String newer(String known, String candidate) {
        if(!validVersion(candidate))return known;
        return !validVersion(known)||compare(candidate,known)>0?candidate:known;
    }
    static boolean due(boolean enabled,boolean foreground,boolean running,long last,long now) {
        return enabled&&foreground&&!running&&(last<0||(now>=last&&now-last>=DAILY_MS));
    }
}
