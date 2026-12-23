package dev.serverdev.antiscope.probe.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tiny HTTP endpoint that serves the generated probe pack. Each push gets its own random path so a
 * cached URL cannot be replayed against another player. The SHA-1 is computed over the exact bytes
 * returned, which is what the client verifies.
 */
public final class PackHttpServer {

    /** One push: the URL handed to the client and the token that identifies its HTTP request. */
    public record ServedPack(String url, String token) {
    }

    private final String bind;
    private final String publicUrl;
    private final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private final Set<String> fetched = ConcurrentHashMap.newKeySet();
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

    /** Stores the pack bytes and returns the URL for a local test caller. */
    public String serve(byte[] pack) {
        return servePack(pack, null, true).url();
    }

    /**
     * Stores the pack bytes and returns the URL the client should download.
     * When no public-url is configured the player's virtual host (the address
     * they connected to) plus the bound port is used. A wildcard/loopback
     * address is never advertised to a remote player.
     */
    public String serve(byte[] pack, String playerHost) {
        return servePack(pack, playerHost).url();
    }

    /** Stores the pack bytes and returns both the URL and the token used for request accounting. */
    public ServedPack servePack(byte[] pack, String playerHost) {
        return servePack(pack, playerHost, false);
    }

    private ServedPack servePack(byte[] pack, String playerHost, boolean allowBindFallback) {
        String token = UUID.randomUUID().toString().replace("-", "") + ".zip";
        files.put(token, pack);
        return new ServedPack(baseUrl(playerHost, allowBindFallback) + "/ah/" + token, token);
    }

    /** True when the client actually requested this token over HTTP. */
    public boolean wasFetched(String token) {
        return token != null && fetched.contains(token);
    }

    /** Drops the pack bytes and the request flag once the push reached a final state. */
    public void release(String token) {
        if (token == null) {
            return;
        }
        files.remove(token);
        fetched.remove(token);
    }

    public int boundPort() {
        return boundPort;
    }

    private String baseUrl(String playerHost, boolean allowBindFallback) {
        if (!publicUrl.isEmpty()) {
            return publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
        }
        String host = usableHost(playerHost) ? playerHost.trim() : null;
        if (host == null && (usableHost(bind) || allowBindFallback)) {
            host = bind;
        }
        if (host == null) {
            throw new IllegalStateException("probe pack URL is not reachable: set probes.pack.public-url"
                    + " to an http(s) URL reachable by players, or a fixed exposed probes.pack.port"
                    + " (bind " + bind + ":" + boundPort + ", player host '" + playerHost + "')");
        }
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return "http://" + host + ":" + boundPort;
    }

    static boolean usableHost(String host) {
        if (host == null) {
            return false;
        }
        String value = host.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        return !value.isEmpty()
                && !value.equals("0.0.0.0")
                && !value.equals("::")
                && !value.equals("::1")
                && !value.equals("localhost")
                && !value.equals("127.0.0.1")
                && !value.equals("0:0:0:0:0:0:0:1");
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            String token = path.substring(path.lastIndexOf('/') + 1);
            byte[] data = files.get(token);
            if (data == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            fetched.add(token);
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
        files.clear();
        fetched.clear();
    }
}