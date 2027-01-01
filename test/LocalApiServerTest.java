package de.tabletmanager.client;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class LocalApiServerTest {
    private static final String TOKEN = "012345678901234567890123456789012345";
    private static int count = 0;
    private static int calls = 0;
    private static int diagCalls=0;
    private static boolean allowed=false;
    private static final LocalApiServer.Handler HANDLER = new LocalApiServer.Handler() {
        public String status() { calls++; return "{\"apiVersion\":1}"; }
        public String diagnostics() throws LocalApiServer.Forbidden {
            diagCalls++;
            if(!allowed)throw new LocalApiServer.Forbidden();
            return "{\"apiVersion\":1,\"history\":\"test event\"}";
        }
        public String command(String json) { calls++; return "{\"ok\":true}"; }
    };
    private static String request(String text) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        LocalApiServer.handle(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), out,
            ("Bearer " + TOKEN).getBytes(StandardCharsets.UTF_8), HANDLER);
        return out.toString("UTF-8");
    }
    private static void test(boolean condition, String title) {
        if (!condition) throw new AssertionError(title);
        System.out.println("PASS: " + title);
        count++;
    }
    public static void main(String[] args) throws Exception {
        String auth = "Authorization: Bearer " + TOKEN + "\r\n";
        test(request("GET /api/status HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 401"), "Missing authentication rejected");
        test(request("GET /api/status HTTP/1.1\r\nAuthorization: Bearer wrong\r\n\r\n").startsWith("HTTP/1.1 401"), "Wrong token rejected");
        test(calls == 0, "Unauthenticated requests never invoke app");
        test(request("GET /api/status HTTP/1.1\r\n"+auth+"\r\n").contains("{\"apiVersion\":1}"), "Authenticated status");
        String payload = "{\"command\":\"display.blank\",\"value\":true}";
        test(request("POST /api/command HTTP/1.1\r\n"+auth+"Content-Type: application/json\r\nContent-Length: "+payload.length()+"\r\n\r\n"+payload).contains("{\"ok\":true}"), "Authenticated command dispatch");
        test(request("GET /api/status HTTP/1.1\r\n"+auth+auth+"\r\n").startsWith("HTTP/1.1 400"), "Duplicate header rejected");
        test(request("POST /api/command HTTP/1.1\r\n"+auth+"Transfer-Encoding: chunked\r\n\r\n").startsWith("HTTP/1.1 400"), "Chunked requests rejected");
        test(request("GET /other HTTP/1.1\r\n"+auth+"\r\n").startsWith("HTTP/1.1 404"), "Unknown path rejected");
        test(request("POST /api/command HTTP/1.1\r\n"+auth+"Content-Type: application/json\r\nContent-Length: 8193\r\n\r\n").startsWith("HTTP/1.1 400"), "Oversized body rejected");
        test(calls == 2, "Only two valid requests reached app");
        test(request("GET /api/diagnostics HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 401"),"Diagnostics require token");
        test(request("GET /api/diagnostics HTTP/1.1\r\nAuthorization: Bearer wrong\r\n\r\n").startsWith("HTTP/1.1 401"),"Wrong token denied diagnostics");
        test(diagCalls==0,"Unauthenticated diagnostics never reaches handler");
        test(request("GET /api/diagnostics HTTP/1.1\r\n"+auth+"\r\n").startsWith("HTTP/1.1 403"),"Disabled local grant denies diagnostics");
        allowed=true;
        test(request("GET /api/diagnostics HTTP/1.1\r\n"+auth+"\r\n").contains("test event"),"Authorized diagnostics");
        test(request("GET /api/diagnostics HTTP/1.1\r\n"+auth+"Content-Length: 1\r\n\r\nx").startsWith("HTTP/1.1 400"),"Diagnostics rejects body");
        test(request("GET /api/diagnostics?path=secret HTTP/1.1\r\n"+auth+"\r\n").startsWith("HTTP/1.1 404"),"No arbitrary diagnostic path");
        test(request("POST /api/diagnostics HTTP/1.1\r\n"+auth+"\r\n").startsWith("HTTP/1.1 404"),"Diagnostics read only");
        test(diagCalls==2,"Only valid requests reach diagnostic handler");
        allowed=false;
        test(request("GET /api/diagnostics HTTP/1.1\r\n"+auth+"\r\n").startsWith("HTTP/1.1 403"),"Revoked grant denies subsequent read");
        LocalApiServer listener=new LocalApiServer(java.net.InetAddress.getLoopbackAddress(),0,TOKEN,HANDLER);
        test(listener.healthy(),"New API listener healthy");
        test(listener.probe(),"Real HTTP self-probe receives authentication challenge");
        test(calls==2,"Self-probe never calls authenticated app handlers");
        listener.close();
        test(!listener.healthy(),"Closed API listener unhealthy");
        test(!listener.probe(),"Closed listener fails self-probe");
        System.out.println(count + " HTTP protocol tests passed");
    }
}
