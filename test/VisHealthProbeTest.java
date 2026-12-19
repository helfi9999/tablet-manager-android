package de.tabletmanager.client;

import java.net.HttpURLConnection;
import java.net.URL;
import java.io.IOException;
import javax.net.ssl.SSLHandshakeException;
import java.util.ArrayList;
import java.util.List;

public final class VisHealthProbeTest {
    private static final String ENDPOINT="http://127.0.0.1:8082/vis-2/index.html";
    private static void require(boolean value,String label) {
        if(!value)throw new AssertionError(label);
    }
    private static final class Fake extends HttpURLConnection {
        final int code;
        final IOException error;
        boolean disconnected;
        Fake(URL url,int code,IOException error){super(url);this.code=code;this.error=error;}
        @Override public int getResponseCode() throws IOException {
            require(!getInstanceFollowRedirects(),"no redirects");
            require(!getUseCaches(),"no cache");
            require(getConnectTimeout()==3000&&getReadTimeout()==3000,"finite timeouts");
            require(getRequestProperty("Authorization")==null&&getRequestProperty("Cookie")==null,"no credentials");
            require(getRequestProperty("Cache-Control").contains("no-cache"),"cache header");
            if(error!=null)throw error;
            return code;
        }
        @Override public void disconnect(){disconnected=true;}
        @Override public boolean usingProxy(){return false;}
        @Override public void connect(){}
    }
    public static void main(String[] args) {
        List<Fake> requests=new ArrayList<>();
        VisHealthProbe.Connector connector=url->{
            Fake c=new Fake(url,requests.isEmpty()?405:200,null);
            requests.add(c);
            return c;
        };
        require(VisHealthProbe.check(ENDPOINT,connector)==VisRecoveryPolicy.Result.AVAILABLE,"fallback succeeds");
        require(requests.size()==2&&"HEAD".equals(requests.get(0).getRequestMethod())&&"GET".equals(requests.get(1).getRequestMethod()),"HEAD then safe GET");
        require(requests.stream().allMatch(c->c.disconnected),"connections closed");
        requests.clear();
        require(VisHealthProbe.check(ENDPOINT,url->{Fake c=new Fake(url,302,null);requests.add(c);return c;})==VisRecoveryPolicy.Result.BLOCKED,"redirect blocked");
        require(requests.size()==1&&requests.get(0).disconnected,"redirect not followed");
        require(VisHealthProbe.check(ENDPOINT,url->new Fake(url,503,null))==VisRecoveryPolicy.Result.UNAVAILABLE,"server down");
        require(VisHealthProbe.check(ENDPOINT,url->new Fake(url,0,new IOException("offline")))==VisRecoveryPolicy.Result.UNAVAILABLE,"network down");
        require(VisHealthProbe.check(ENDPOINT,url->new Fake(url,0,new SSLHandshakeException("bad certificate")))==VisRecoveryPolicy.Result.BLOCKED,"TLS fails closed");
        require(VisHealthProbe.check(ENDPOINT+"?secret=123",url->{throw new AssertionError("query sent");})==VisRecoveryPolicy.Result.BLOCKED,"query endpoint refused");
        require(VisHealthProbe.check("http://host/api/action",url->{throw new AssertionError("action sent");})==VisRecoveryPolicy.Result.BLOCKED,"non-VIS endpoint refused");
        System.out.println("VisHealthProbeTest passed");
    }
}
