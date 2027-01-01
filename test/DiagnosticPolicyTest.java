package de.tabletmanager.client;

public final class DiagnosticPolicyTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        String history="";
        for(int i=0;i<310;i++)history=DiagnosticPolicy.append(history,"event "+i);
        check(history.split("\n").length==300,"bounded event count");
        check(history.startsWith("event 10\n"),"oldest entries removed");
        check(history.endsWith("event 309"),"newest entry retained");
        check(DiagnosticPolicy.append("","first\nsecond\rthird").equals("first second third"),"single-line event");
        StringBuilder longLine=new StringBuilder();for(int i=0;i<300;i++)longLine.append('x');
        check(DiagnosticPolicy.append("",longLine.toString()).length()==220,"bounded event length");
        check(DiagnosticPolicy.setupFresh(100,9999),"fresh listener setup");
        check(!DiagnosticPolicy.setupFresh(100,10100),"hung listener setup");
        check(!DiagnosticPolicy.setupFresh(-1,500),"no pending setup");
        check(DiagnosticPolicy.clientHealthy(0,20000000000L),"idle socket healthy");
        check(DiagnosticPolicy.clientHealthy(1000000000L,3000000000L),"active request healthy");
        check(!DiagnosticPolicy.clientHealthy(1000000000L,16000000000L),"stalled client detected");
        check(!DiagnosticPolicy.canReadRemotely(false,false),"inactive and no grant");
        check(!DiagnosticPolicy.canReadRemotely(true,false),"grant required");
        check(!DiagnosticPolicy.canReadRemotely(false,true),"active API required");
        check(DiagnosticPolicy.canReadRemotely(true,true),"explicit grant and active API");
        System.out.println("DiagnosticPolicyTest passed");
    }
}
