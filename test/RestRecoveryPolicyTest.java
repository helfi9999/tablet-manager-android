package de.tabletmanager.client;

public final class RestRecoveryPolicyTest {
    private static int count;
    private static void test(boolean condition,String title){
        if(!condition)throw new AssertionError(title);
        System.out.println("PASS: "+title);
        count++;
    }
    public static void main(String[] args) {
        RestRecoveryPolicy p=new RestRecoveryPolicy();
        p.bound(0);
        test(p.beginProbe(0),"First local probe due");
        test(!p.beginProbe(100),"Overlapping probe suppressed");
        p.finishProbe(false);
        test(!p.failed()&&p.probeState().equals("failed-1"),"Single failure tolerated");
        test(!p.beginProbe(59999),"Probe interval respected");
        test(p.beginProbe(60000),"Second probe due");
        p.finishProbe(false);
        test(p.failed(),"Two failures require rebind");
        p.closed(true);p.bound(60000);
        test(!p.failed()&&p.beginProbe(60000),"New listener has independent probe state");
        p.finishProbe(true);
        test(p.probeState().equals("ok"),"Healthy HTTP response recorded");
        test(!p.idleRebindDue(10000000),"No idle rebind before regular authenticated polling");
        p.authenticatedStatus(60000);
        test(!p.idleRebindDue(10000000),"One request does not establish regular polling");
        p.authenticatedStatus(90000);
        test(p.statusAgeSeconds(100000)==10,"Status age monotonic");
        test(!p.idleRebindDue(389999),"No rebind before five minutes");
        test(p.idleRebindDue(390000),"Missing regular requests trigger idle rebind");
        p.idleRebindStarted();
        p.closed(true);p.bound(390000);
        test(!p.idleRebindDue(690000),"Second idle rebind backed off");
        test(p.idleRebindDue(1290000),"Persistent outage retries after 15 min");
        p.authenticatedStatus(1295000);
        test(!p.idleRebindDue(2000000),"Recovered request resets previous cadence and backoff");
        p.authenticatedStatus(1325000);
        test(p.idleRebindDue(1625000),"Restored regular polling arms recovery again");
        p.closed(false);p.bound(1625000);
        test(p.statusAgeSeconds(2000000)==-1&&!p.idleRebindDue(2000000),"Explicit lifecycle stop resets monitoring");
        System.out.println(count+" REST recovery tests passed");
    }
}
