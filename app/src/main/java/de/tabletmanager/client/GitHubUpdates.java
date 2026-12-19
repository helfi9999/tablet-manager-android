package de.tabletmanager.client;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class GitHubUpdates {
    private static final int MAX_BYTES=1024*1024;

    /** No local configuration, token or device telemetry is included. Default HTTPS validation. */
    static String check() throws Exception {
        HttpURLConnection conn=(HttpURLConnection)new URL(UpdatePolicy.API_URL).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("Accept","application/vnd.github+json");
        conn.setRequestProperty("User-Agent","Tablet-Manager-Client");
        try {
            if(conn.getResponseCode()!=200)throw new IOException("GitHub release request failed");
            long started=System.nanoTime();
            ByteArrayOutputStream body=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()) {
                byte[] buffer=new byte[4096];
                int n;
                while((n=in.read(buffer))!=-1) {
                    if(body.size()+n>MAX_BYTES||System.nanoTime()-started>25_000_000_000L)
                        throw new IOException("Release response too large or slow");
                    body.write(buffer,0,n);
                }
            }
            return latest(new JSONArray(new String(body.toByteArray(),StandardCharsets.UTF_8)));
        } finally {conn.disconnect();}
    }

    static String latest(JSONArray releases) {
        String latest=null;
        for(int i=0;i<Math.min(releases.length(),30);i++) {
            JSONObject release=releases.optJSONObject(i);
            if(release==null)continue;
            JSONArray assets=release.optJSONArray("assets");
            if(assets==null)continue;
            for(int j=0;j<assets.length();j++) {
                JSONObject asset=assets.optJSONObject(j);
                if(asset==null)continue;
                String v=UpdatePolicy.releaseVersion(release.optString("tag_name",""),asset.optString("name",""),
                    asset.optString("browser_download_url",""),asset.optString("state",""),asset.optLong("size",0),
                    release.optBoolean("draft",true),release.optBoolean("prerelease",true));
                latest=UpdatePolicy.newer(latest,v);
            }
        }
        return latest;
    }
}
