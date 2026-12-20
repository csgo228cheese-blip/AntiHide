package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.session.PackState;

/**
 * Probes the player's own machine for the local HTTP server LiquidBounce Nextgen keeps for its
 * theme system (port 15000). A normal client fails the download; LiquidBounce accepts it.
 *
 * <p>This is a single, configured port, never a scan. It is off by default and only runs while the
 * silent pack is applied, so the failure toast stays invisible.</p>
 */
public final class LocalhostPackProbe {

    private LocalhostPackProbe() {
    }

    public static String url(int port) {
        return "http://127.0.0.1:" + port + "/default/img/steve.png";
    }

    public static String sha1() {
        // Arbitrary but stable: the client only compares it after a successful download.
        return "0000000000000000000000000000000000000000";
    }

    public static boolean indicatesLocalServer(PackStatus status) {
        return status == PackStatus.ACCEPTED
                || status == PackStatus.DOWNLOADED
                || status == PackStatus.FAILED_RELOAD;
    }

    public static boolean indicatesNoLocalServer(PackStatus status) {
        return status == PackStatus.FAILED_DOWNLOAD
                || status == PackStatus.DECLINED
                || status == PackStatus.DISCARDED
                || status == PackStatus.INVALID_URL
                || status == PackStatus.TIMEOUT;
    }

    public static PackState toState(PackStatus status) {
        if (indicatesLocalServer(status)) {
            return PackState.LOADED;
        }
        return PackState.BYPASSED;
    }
}