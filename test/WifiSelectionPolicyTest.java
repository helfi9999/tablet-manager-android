package de.tabletmanager.client;
import java.util.Arrays;
import java.util.Collections;
public final class WifiSelectionPolicyTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check("wifi".equals(WifiSelectionPolicy.choose(Arrays.asList("wifi","new"),"wifi","new")));
        check("new".equals(WifiSelectionPolicy.choose(Arrays.asList("new","other"),"old","new")));
        check("wifi".equals(WifiSelectionPolicy.choose(Collections.singletonList("wifi"),"old","mobile")));
        check(WifiSelectionPolicy.choose(Arrays.asList("wifi","other"),"old","mobile")==null);
        check(WifiSelectionPolicy.choose(Collections.emptyList(),"old","mobile")==null);
        System.out.println("WifiSelectionPolicyTest passed");
    }
}
