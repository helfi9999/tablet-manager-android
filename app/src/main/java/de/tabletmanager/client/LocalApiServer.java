package de.tabletmanager.client;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Small, authenticated local-only HTTP endpoint. No third-party HTTP stack. */
final class LocalApiServer implements Closeable {
    interface Handler {
        String status() throws Exception;
        String diagnostics() throws Exception;
        String command(String json) throws Exception;
    }

    static final class BadRequest extends Exception {
        BadRequest(String message) { super(message); }
    }

    static final class Forbidden extends Exception { private static final long serialVersionUID=1L; }

    private final ServerSocket server;
    private final byte[] expectedToken;
    private final Handler handler;
    private volatile boolean running = true;
    private volatile Socket current;
    private volatile long clientStarted;
    private final Thread worker;

    LocalApiServer(InetAddress wifiAddress, int port, String token, Handler handler) throws IOException {
        if (token == null || token.length() < 32) throw new IllegalArgumentException("Invalid API token");
        expectedToken = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        this.handler = handler;
        server = new ServerSocket();
        try { server.setReuseAddress(true); server.bind(new InetSocketAddress(wifiAddress, port), 8); }
        catch (IOException e) { server.close(); throw e; }
        worker = new Thread(this::serve, "tablet-manager-http");
        worker.setDaemon(true);
        worker.start();
    }

    private void serve() {
        try {
            while (running) {
                // A failed accept is a listener failure, not a malformed client.
                // Exit rather than spinning on a permanently unusable socket.
                Socket accepted=server.accept();
                try (Socket client = accepted) {
                    current = client;
                    clientStarted=System.nanoTime();
                    client.setSoTimeout(2000);
                    handle(client.getInputStream(), client.getOutputStream(), expectedToken, handler);
                } catch (IOException ignored) {
                    // A disconnected/malformed client must not stop the listener or expose a token.
                } finally { clientStarted=0;current = null; }
            }
        } catch (IOException ignored) {
            // The watchdog replaces a failed listener.
        } finally {
            running=false;
            try { server.close(); } catch(IOException ignored) {}
        }
    }

    /** Test the real HTTP listener on its exact bound address. No token, command
     * or user data is sent. 401 is the expected response; no UI handler is called.
     * Always execute on a background thread. */
    boolean probe() {
        if(!healthy())return false;
        try(Socket client=new Socket()){
            client.connect(server.getLocalSocketAddress(),1000);
            client.setSoTimeout(4500);
            OutputStream out=client.getOutputStream();
            out.write("GET /api/status HTTP/1.1\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return "HTTP/1.1 401 Unauthorized".equals(line(client.getInputStream(),128,System.nanoTime()+4500000000L));
        }catch(IOException|BadRequest|RuntimeException e){return false;}
    }

    boolean busy(){return clientStarted!=0;}

    private static String line(InputStream in, int max, long deadline) throws IOException, BadRequest {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        while (data.size() <= max) {
            if (System.nanoTime() > deadline) throw new BadRequest("Request timeout");
            int b = in.read();
            if (b == -1) throw new EOFException();
            if (b == 10) {
                byte[] raw = data.toByteArray();
                int n = raw.length;
                if (n == 0 || raw[n - 1] != 13) throw new BadRequest("Invalid line ending");
                return new String(raw, 0, n - 1, StandardCharsets.US_ASCII);
            }
            if (b != 13 && b != 9 && (b < 32 || b > 126)) throw new BadRequest("Invalid header");
            data.write(b);
        }
        throw new BadRequest("Header too long");
    }

    private static void reply(OutputStream out, int code, String json) throws IOException {
        String reason;
        switch (code) {
            case 200: reason = "OK"; break;
            case 401: reason = "Unauthorized"; break;
            case 403: reason = "Forbidden"; break;
            case 404: reason = "Not Found"; break;
            case 500: reason = "Internal Server Error"; break;
            default: reason = "Bad Request";
        }
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        out.write(("HTTP/1.1 " + code + " " + reason + "\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Connection: close\r\nCache-Control: no-store\r\n" +
            "Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    static void handle(InputStream raw, OutputStream out, byte[] token, Handler handler) throws IOException {
        InputStream in = new BufferedInputStream(raw);
        long deadline = System.nanoTime() + 4_000_000_000L;
        try {
            String[] request = line(in, 2048, deadline).split(" ", -1);
            if (request.length != 3 || (!request[2].equals("HTTP/1.1") && !request[2].equals("HTTP/1.0")))
                throw new BadRequest("Invalid request");
            Map<String, String> headers = new HashMap<>();
            int total = 0;
            while (true) {
                String h = line(in, 1024, deadline);
                total += h.length();
                if (total > 8192 || headers.size() > 40) throw new BadRequest("Too many headers");
                if (h.isEmpty()) break;
                int colon = h.indexOf(':');
                if (colon < 1) throw new BadRequest("Invalid header");
                String key = h.substring(0, colon).toLowerCase(Locale.ROOT);
                if (!key.matches("[a-z0-9-]+") || headers.containsKey(key)) throw new BadRequest("Invalid header");
                headers.put(key, h.substring(colon + 1).trim());
            }
            String provided = headers.get("authorization");
            if (provided == null || !MessageDigest.isEqual(token, provided.getBytes(StandardCharsets.UTF_8))) {
                reply(out, 401, "{\"ok\":false,\"error\":\"Unauthorized\"}");
                return;
            }
            // No browser CORS, chunked encoding, upgrade or arbitrary routing.
            if (headers.containsKey("transfer-encoding") || headers.containsKey("upgrade"))
                throw new BadRequest("Unsupported encoding");
            if (request[0].equals("GET") && request[1].equals("/api/status")) {
                if (headers.containsKey("content-length") && !headers.get("content-length").equals("0"))
                    throw new BadRequest("Unexpected body");
                reply(out, 200, handler.status());
                return;
            }
            if (request[0].equals("GET") && request[1].equals("/api/diagnostics")) {
                if (headers.containsKey("content-length") && !headers.get("content-length").equals("0"))
                    throw new BadRequest("Unexpected body");
                reply(out, 200, handler.diagnostics());
                return;
            }
            if (request[0].equals("POST") && request[1].equals("/api/command")) {
                String type = headers.get("content-type");
                String length = headers.get("content-length");
                if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json") ||
                    length == null || !length.matches("[0-9]{1,5}")) throw new BadRequest("Invalid body");
                int n = Integer.parseInt(length);
                if (n < 2 || n > 8192) throw new BadRequest("Invalid body length");
                byte[] body = new byte[n];
                int offset = 0;
                while (offset < n) {
                    if (System.nanoTime() > deadline) throw new BadRequest("Request timeout");
                    int read = in.read(body, offset, n - offset);
                    if (read < 0) throw new EOFException();
                    offset += read;
                }
                reply(out, 200, handler.command(new String(body, StandardCharsets.UTF_8)));
                return;
            }
            reply(out, 404, "{\"ok\":false,\"error\":\"Unknown endpoint\"}");
        } catch (Forbidden e) {
            reply(out, 403, "{\"ok\":false,\"error\":\"Diagnostics not permitted\"}");
        } catch (BadRequest e) {
            reply(out, 400, "{\"ok\":false,\"error\":\"Invalid request or unsupported command\"}");
        } catch (EOFException e) {
            // Incomplete connection; nothing to execute.
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            reply(out, 500, "{\"ok\":false,\"error\":\"Device operation failed\"}");
        }
    }

    boolean healthy(){
        return running&&!server.isClosed()&&worker.isAlive()
            &&DiagnosticPolicy.clientHealthy(clientStarted,System.nanoTime());
    }

    @Override public void close() {
        running = false;
        try { server.close(); } catch (IOException ignored) {}
        Socket client = current;
        if (client != null) try { client.close(); } catch (IOException ignored) {}
    }
}
