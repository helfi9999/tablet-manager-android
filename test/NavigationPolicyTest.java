package de.tabletmanager.client;

public final class NavigationPolicyTest {
    private static void require(boolean value,String label) {
        if(!value)throw new AssertionError(label);
    }
    public static void main(String[] args) {
        String home="http://vis-host:8082/vis-2/index.html?main#main";
        String other="http://vis-host:8082/vis-2/index.html?main#Fenster";
        require(!NavigationPolicy.addressChanged(home,home),"unchanged settings");
        require(!NavigationPolicy.loadOnSave(home,home,true),"changing other settings never reloads");
        require(NavigationPolicy.loadOnSave(home,other,true),"changed view fragment");
        require(NavigationPolicy.loadOnSave("",home,true),"first configuration");
        require(NavigationPolicy.addressChanged(home,""),"cleared address cancels pending startup");
        require(!NavigationPolicy.loadOnSave(home,"",false),"clear without loading an empty URL");
        require(!NavigationPolicy.loadOnSave(home,"file:///x",false),"unsafe URL");
        require(!NavigationPolicy.loadOnSave("", "",false),"no configured address");
        System.out.println("NavigationPolicyTest passed");
    }
}
