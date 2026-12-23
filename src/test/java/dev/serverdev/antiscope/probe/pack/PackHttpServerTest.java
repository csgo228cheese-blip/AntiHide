package dev.serverdev.antiscope.probe.pack;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackHttpServerTest {

    private PackHttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void servesExactBytesAnd404sUnknownPaths() throws Exception {
        server = new PackHttpServer("127.0.0.1", 0, "");
        byte[] pack = PackBuilder.build(java.util.List.of(), true);
        String url = server.serve(pack);

        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<byte[]> response = client.send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());

        assertEquals(200, response.statusCode());
        assertTrue(Arrays.equals(pack, response.body()));
        assertEquals(PackBuilder.sha1(pack), PackBuilder.sha1(response.body()));

        HttpResponse<Void> missing = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.boundPort() + "/ah/none.zip"))
                        .GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(404, missing.statusCode());
    }

    @Test
    void playerVirtualHostIsUsedInsteadOfLoopbackWildcard() {
        server = new PackHttpServer("0.0.0.0", 0, "");
        byte[] pack = PackBuilder.build(java.util.List.of(), true);

        String url = server.serve(pack, "play.example.com");
        assertTrue(url.startsWith("http://play.example.com:" + server.boundPort() + "/ah/"));
        assertThrows(IllegalStateException.class, () -> server.serve(pack, "127.0.0.1"));
        assertThrows(IllegalStateException.class, () -> server.serve(pack, "localhost"));
    }

    @Test
    void staticZipPublicUrlIsRecognised() {
        assertTrue(PackShimService.isStaticPackUrl("https://cdn.example.com/antiscope-pack.zip"));
        assertTrue(PackShimService.isStaticPackUrl(" https://cdn.example.com/PACK.ZIP "));
        assertTrue(!PackShimService.isStaticPackUrl("https://cdn.example.com/packs/"));
        assertTrue(!PackShimService.isStaticPackUrl(""));
        assertTrue(!PackShimService.isStaticPackUrl(null));
    }

    @Test
    void publicUrlOverridesHost() {
        server = new PackHttpServer("127.0.0.1", 0, "https://cdn.example.com/packs/");
        String url = server.serve(PackBuilder.build(java.util.List.of(), true));

        assertTrue(url.startsWith("https://cdn.example.com/packs/ah/"));
        assertTrue(url.endsWith(".zip"));
    }

    @Test
    void tracksWhetherTheClientFetchedThePushedPack() throws Exception {
        server = new PackHttpServer("127.0.0.1", 0, "");
        byte[] pack = PackBuilder.build(java.util.List.of(), true);
        PackHttpServer.ServedPack served = server.servePack(pack, "example.com");
        assertTrue(served.url().startsWith("http://example.com:"));
        assertTrue(served.token().endsWith(".zip"));
        assertTrue(!server.wasFetched(served.token()));

        String localUrl = served.url().replace("example.com", "127.0.0.1");
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<byte[]> response = client.send(
                HttpRequest.newBuilder(URI.create(localUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, response.statusCode());
        assertTrue(server.wasFetched(served.token()));

        server.release(served.token());
        assertTrue(!server.wasFetched(served.token()));
        HttpResponse<Void> afterRelease = client.send(
                HttpRequest.newBuilder(URI.create(localUrl)).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(404, afterRelease.statusCode());

        PackHttpServer.ServedPack unfetched = server.servePack(pack, "example.com");
        assertTrue(!server.wasFetched(unfetched.token()));
    }
}