package dev.serverdev.antiscope.probe.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tiny HTTP endpoint that serves the generated probe pack. Each push gets its own random path so a
 * cached URL cannot be replayed against another player. The SHA-1 is computed over the exact bytes
 * returned, which is what the client verifies.
 */
public final class PackHttpServer {

    private final String bind;
    private final String publicUrl;
    private final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private HttpServer server;
    private int boundPort;

    public PackHttpServer(String bind, int port, String publicUrl) {
        this.bind = bind == null || bind.isBlank() ? "0.0.0.0" : bind;
        this.publicUrl = publicUrl == null ? "" : publicUrl.trim();
        try {
            server = HttpServer.create(new InetSocketAddress(this.bind, Math.max(0, port)), 0);
            server.createContext("/ah/", this::handle);
            server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(2, runnable -> {
                Thread thread = new Thread(runnable, "AntiScope-PackHttp");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
            boundPort = server.getAddress().getPort();
        } catch (IOException error) {
            throw new IllegalStateException("Could not start the pack HTTP server on " + this.bind
                    + ":" + port + ": " + error.getMessage(), error);
        }
    }

    /** Stores the pack bytes and returns the URL the client should download. */
    public String serve(byte[] pack) {
        String token = UUID.randomUUID().toString().replace("-", "") + ".zip";
        files.put(token, pack);
        return baseUrl() + "/ah/" + token;
    }

    public int boundPort() {
        return boundPort;
    }

    private String baseUrl() {
        if (!publicUrl.isEmpty()) {
            return publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
        }
        String host = bind.equals("0.0.0.0") || bind.equals("::") ? "127.0.0.1" : bind;
        return "http://" + host + ":" + boundPort;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            byte[] data = files.get(path.substring(path.lastIndexOf('/') + 1));
            if (data == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }
}