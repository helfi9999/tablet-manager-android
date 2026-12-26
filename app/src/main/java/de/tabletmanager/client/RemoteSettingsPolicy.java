package de.tabletmanager.client;

import java.net.URI;
import java.util.Map;
import java.util.LinkedHashMap;

/** Strict allowlist: validate the entire incoming patch before touching any preferences. */
final class RemoteSettingsPolicy {
    static final String ALLOWED="remoteSettingsAllowed";

    static String preferenceKey(String key) {
        return "autoStartEnabled".equals(key)?StartupPolicy.AUTO_START:key;
    }

    static boolean validUrl(String value) {
        if(value.length()==0||value.length()>4096||value.matches("(?s).*[\\s\\p{Cntrl}\\\\].*"))return false;
        try {
            URI uri=new URI(value);
            String scheme=uri.getScheme();
            return ("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme))&&
                uri.getHost()!=null&&uri.getRawUserInfo()==null&&uri.getPort()<=65535;
        } catch(Exception e) {return false;}
    }

    static Map<String,Object> validate(Map<String,Object> patch) {
        if(patch==null||patch.isEmpty())throw new IllegalArgumentException("Empty settings");
        Map<String,Object> validated=new LinkedHashMap<>();
        for(Map.Entry<String,Object> entry:patch.entrySet()) {
            String key=entry.getKey();
            Object value=entry.getValue();
            switch(key) {
                case "startUrl":
                    if(!(value instanceof String)||!validUrl((String)value))throw new IllegalArgumentException("Invalid address");
                    break;
                case "webInitialScale":case "webTextZoom":case "cameraSensitivity":
                    if(!(value instanceof Number))throw new IllegalArgumentException("Invalid number");
                    double n=((Number)value).doubleValue();
                    if(Double.isNaN(n)||Double.isInfinite(n)||n!=Math.floor(n)||n<0||n>300)
                        throw new IllegalArgumentException("Invalid number");
                    int i=(int)n;
                    if(("webInitialScale".equals(key)&&!WebDisplayPolicy.validScale(i))||
                        ("webTextZoom".equals(key)&&!WebDisplayPolicy.validText(i))||
                        ("cameraSensitivity".equals(key)&&(i<1||i>100)))throw new IllegalArgumentException("Invalid range");
                    value=i;
                    break;
                case "webZoomEnabled":case "webOverview":case "webWideViewport":case "webDesktopMode":
                case "webResetZoom":case "webPositionLock":case "autoStartEnabled":case "fullscreenOnStart":
                case "visRecoveryEnabled":case "physicalSleepEnabled":
                    if(!(value instanceof Boolean))throw new IllegalArgumentException("Invalid switch");
                    break;
                default:throw new IllegalArgumentException("Unsupported setting");
            }
            validated.put(key,value);
        }
        return validated;
    }
}
