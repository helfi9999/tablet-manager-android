package de.tabletmanager.client;

import java.net.HttpURLConnection;
import java.net.URL;
import javax.net.ssl.SSLException;

/** Short, cache-free, credential-free probe of a validated VIS runtime endpoint. */
final class VisHealthProbe {
    interface Connector { HttpURLConnection open(URL url) throws Exception; }

    static VisRecoveryPolicy.Result check(String endpoint,Connector connector) {
        // Only accept the exact query-free, fragment-free canonical runtime URL.
        if(endpoint==null||!endpoint.equals(VisRecoveryPolicy.endpoint(endpoint)))
            return VisRecoveryPolicy.Result.BLOCKED;
        try {
            URL url=new URL(endpoint);
            int code=request(url,"HEAD",connector);
            // Some web servers do not implement HEAD. Read only response headers for GET.
            if(code==405||code==501)code=request(url,"GET",connector);
            return VisRecoveryPolicy.httpResult(code);
        } catch(SSLException|SecurityException e) {
            return VisRecoveryPolicy.Result.BLOCKED;
        } catch(Exception e) {
            return VisRecoveryPolicy.Result.UNAVAILABLE;
        }
    }

    private static int request(URL url,String method,Connector connector) throws Exception {
        HttpURLConnection conn=connector.open(url);
        try {
            conn.setRequestMethod(method);
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(3000);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Cache-Control","no-cache, no-store");
            conn.setRequestProperty("Pragma","no-cache");
            // Do not copy WebView cookies, API credentials, query strings or fragments.
            return conn.getResponseCode();
        } finally {conn.disconnect();}
    }
}
