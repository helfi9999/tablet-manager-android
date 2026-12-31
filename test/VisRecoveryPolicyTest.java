package de.tabletmanager.client;

public final class VisRecoveryPolicyTest {
    private static void require(boolean value,String label) {
        if(!value)throw new AssertionError(label);
    }
    private static final String BASE="http://192.168.178.59:8082/vis-2/";
    private static final String START=BASE+"#main";
    private static final String VIEW=BASE+"?main#Fenster";
    private static final String CHECK=BASE+"index.html";
    private static final VisRecoveryPolicy.Result UP=VisRecoveryPolicy.Result.AVAILABLE;
    private static final VisRecoveryPolicy.Result DOWN=VisRecoveryPolicy.Result.UNAVAILABLE;
    private static final VisRecoveryPolicy.Result BLOCKED=VisRecoveryPolicy.Result.BLOCKED;

    public static void main(String[] args) {
        require(CHECK.equals(VisRecoveryPolicy.endpoint(START)),"root URL normalizes");
        require(CHECK.equals(VisRecoveryPolicy.endpoint(VIEW)),"query and hash stripped");
        require("https://example.test:443/vis/index.html".equals(VisRecoveryPolicy.endpoint("https://EXAMPLE.test/vis/#Home")),"VIS one and default port");
        require("http://[::1]:80/vis-2/index.html".equals(VisRecoveryPolicy.endpoint("http://[::1]/vis-2/#Home")),"IPv6 endpoint");
        for(String bad:new String[]{"http://host/vis-2/edit.html?main","http://host/action","http://host/x/../vis-2/","http://host/%2e/vis-2/","http://u:p@host/vis-2/","file:///vis-2/index.html","http://host:99999/vis-2/","http://host:0/vis-2/"})
            require(VisRecoveryPolicy.endpoint(bad)==null,"reject "+bad);
        for(int code:new int[]{200,204,299})require(VisRecoveryPolicy.httpResult(code)==UP,"up "+code);
        for(int code:new int[]{-1,404,408,429,500,502,503})require(VisRecoveryPolicy.httpResult(code)==DOWN,"transient "+code);
        for(int code:new int[]{301,302,400,401,403})require(VisRecoveryPolicy.httpResult(code)==BLOCKED,"blocked "+code);
        VisRecoveryPolicy p=new VisRecoveryPolicy();
        p.reset(false,START,VIEW);
        require(!p.active()&&!p.enabled()&&"off".equals(p.status()),"opt-in default");
        require(!p.checked(UP,0,1000),"disabled no reload");
        p.reset(true,START,VIEW);
        require(p.active()&&VIEW.equals(p.target()),"same runtime target");
        require(!p.checked(UP,0,1000)&&"reachable".equals(p.status()),"initial healthy no reload");
        require(!p.checked(UP,10000,11000),"healthy no periodic reload");
        require(!p.checked(DOWN,11000,12000)&&!p.pending(),"one probe failure does not reload");
        require(!p.checked(UP,12000,13000)&&!p.pending(),"isolated probe failure recovered without reload");
        require(!p.checked(DOWN,13000,14000)&&!p.pending(),"failure streak reset");
        require(!p.checked(DOWN,14000,15000)&&p.pending(),"two consecutive failures mark outage");
        require(p.checked(UP,15000,16000),"recover confirmed outage");
        p.reset(true,START,VIEW);
        p.wifiLost();
        require(p.pending()&&"waitingWifi".equals(p.status()),"wifi loss pending");
        p.observe("chrome-error://chromewebdata/");
        p.observeCurrent(BASE+"?main");
        p.pageStarted(BASE+"index.html?main");
        require(VIEW.equals(p.target()),"preserve route during error and page start");
        require(!p.checked(DOWN,20000,21000)&&p.pending(),"offline no reload");
        require(p.checked(UP,30000,31000)&&!p.pending(),"restored exactly one reload");
        require(p.lastReload()==31000&&"reloading".equals(p.status()),"last automatic reload time");
        require(!p.checked(UP,31000,32000),"no repeat on next success");
        int generation=p.generation();
        p.mainError(BASE+"?main",DOWN);
        require(p.generation()!=generation&&p.pending(),"main error invalidates stale in-flight probe");
        require(!p.checked(UP,40000,41000)&&"waitingRetry".equals(p.status()),"retry cooldown");
        require(p.checked(UP,60000,61000),"retry when cooldown reached");
        // New hash route while healthy is the next recovery target, not start page.
        String next=BASE+"?main#Kueche";
        p.observe(next);p.wifiLost();
        require(next.equals(p.target()),"most recent hash");
        require(p.checked(UP,90000,91000),"later independent outage");
        // Unrelated page cannot trigger navigation back to VIS.
        generation=p.generation();
        p.observe("https://example.test/vis-2/?main");
        require(!p.active()&&!p.pending()&&p.generation()!=generation,"leave configured origin");
        require(!p.checked(UP,120000,121000),"stale result no target");
        p.reset(true,START,VIEW);
        p.mainError(BASE+"?other",DOWN);
        require(!p.pending(),"ignore different project error");
        p.mainError(BASE+"?main",BLOCKED);
        require(!p.pending()&&"blocked".equals(p.status()),"authentication/certificate block");
        p.wifiLost();
        require(!p.checked(UP,130000,131000)&&"blocked".equals(p.status()),"do not bypass page block");
        p.reset(true,START,VIEW);
        require(!p.checked(BLOCKED,140000,141000)&&!p.pending(),"normal auth/redirect not an outage");
        p.wifiLost();
        require(!p.checked(BLOCKED,150000,151000)&&p.pending(),"auth probe does not reload");
        require(p.checked(UP,160000,161000),"only reload after available");
        p.reset(true,START,VIEW);
        generation=p.generation();
        p.invalidateProbe();
        require(p.generation()!=generation,"pause invalidates old probe");
        p.reset(true,"http://host/action","http://host/action");
        require(!p.active()&&"idle".equals(p.status()),"no arbitrary health URL");
        // A physical wake is a separate recovery trigger even with a healthy server.
        p.reset(true,START,VIEW);
        require(p.physicalWake(60000)==-1&&!p.pending(),"ordinary resume no refresh");
        p.physicalSleepStarted(0);
        require(p.physicalWake(59999)==-1&&!p.pending(),"short sleep no refresh");
        p.physicalSleepStarted(100000);
        p.physicalSleepStarted(101000); // onStop must not restart the clock
        generation=p.generation();
        require(p.physicalWake(160000)==60000&&p.pending(),"long sleep schedules refresh at threshold");
        require(p.generation()!=generation,"wake invalidates stale probe");
        require(p.physicalWake(160001)==-1,"consume wake once");
        require(!p.checked(DOWN,160000,161000)&&p.pending(),"wait for server after physical wake");
        require(!p.checked(BLOCKED,160001,161001)&&p.pending(),"blocked probe does not reload");
        require(p.checked(UP,160002,161002)&&VIEW.equals(p.target()),"reload current route after physical wake");
        require(!p.checked(UP,170000,171000),"healthy probe does not reload again");

        p.reset(true,START,VIEW);
        p.physicalSleepStarted(0);
        p.observe(BASE+"?main#Kueche");
        require(p.physicalWake(61000)==61000&&p.pending(),"hash navigation preserves cycle");
        require(p.checked(UP,61000,62000)&&next.equals(p.target()),"latest hash is retained");
        p.reset(true,START,VIEW);
        p.physicalSleepStarted(0);
        p.observe(BASE+"?other#Main");
        require(p.physicalWake(61000)==-1&&!p.pending(),"new project cancels old sleep");
        p.reset(true,START,VIEW);
        p.physicalSleepStarted(0);
        p.observe("https://other.test/vis-2/?main");
        require(p.physicalWake(61000)==-1&&!p.pending(),"leaving VIS cancels old sleep");
        p.reset(false,START,VIEW);
        p.physicalSleepStarted(0);
        require(p.physicalWake(61000)==-1&&!p.pending(),"disabled wake recovery");
        p.reset(true,START,VIEW);
        p.physicalSleepStarted(0);
        p.mainError(BASE+"?main",BLOCKED);
        require(p.physicalWake(61000)==-1&&!p.pending(),"blocked document cannot wake reload");
        p.reset(true,START,VIEW);
        p.physicalSleepStarted(0);
        p.reset(true,START,VIEW);
        require(p.physicalWake(61000)==-1&&!p.pending(),"reset cancels old cycle");
        System.out.println("VisRecoveryPolicyTest passed");
    }
}
