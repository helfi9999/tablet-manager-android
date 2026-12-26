package de.tabletmanager.client;

import java.util.Map;
import java.util.LinkedHashMap;

public final class RemoteSettingsPolicyTest {
    private static void check(boolean value) {
        if(!value)throw new AssertionError("Remote settings policy failed");
    }
    private static void reject(String key,Object value) {
        Map<String,Object> input=new LinkedHashMap<>();
        input.put("webTextZoom",110);
        input.put(key,value);
        try { RemoteSettingsPolicy.validate(input);throw new AssertionError("Accepted invalid patch"); }
        catch(IllegalArgumentException expected) {}
    }
    public static void main(String[] args) {
        Map<String,Object> input=new LinkedHashMap<>();
        input.put("startUrl","http://192.168.178.59:8082/vis-2/?main#Fenster");
        input.put("webInitialScale",75);
        input.put("webTextZoom",150.0);
        input.put("cameraSensitivity",1);
        input.put("autoStartEnabled",true);
        input.put("physicalSleepEnabled",false);
        Map<String,Object> result=RemoteSettingsPolicy.validate(input);
        check(result.size()==6&&result.get("webTextZoom").equals(150));
        check(RemoteSettingsPolicy.preferenceKey("autoStartEnabled").equals(StartupPolicy.AUTO_START));
        reject("token","secret");reject("apiEnabled",true);reject("remoteSettingsAllowed",true);
        reject("physicalSleepRemoteAllowed",true);reject("physicalSleepEnabled","true");reject("androidScreenTimeoutSeconds",15);
        reject("cameraEnabled",true);reject("webPositionLock","true");reject("webInitialScale",9);
        reject("cameraSensitivity",101);reject("webTextZoom",50.5);reject("webTextZoom",Double.NaN);
        reject("startUrl","file:///etc/passwd");reject("startUrl","http://user:pass@example.org/");
        reject("startUrl","http://example.org/a b");reject("startUrl","http://example.org/\\bad");
        check(RemoteSettingsPolicy.validUrl("https://example.org/vis-2/?main#Fenster"));
        check(RemoteSettingsPolicy.validUrl("http://[::1]:8082/vis-2/"));
        System.out.println("RemoteSettingsPolicyTest passed");
    }
}
