package dev.serverdev.antiscope.fingerprint;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * TrackPack-style cache fingerprint: the client is asked for packs it either already has in its
 * shared {@code .minecraft/downloads} cache or has to download from a dead URL. A cached pack
 * answers DISCARDED, a missing one FAILED_DOWNLOAD, so the statuses form a bit mask that survives
 * account and IP changes.
 *
 * <p>This identifies a device, not a cheat client. It is off by default and refuses to run without
 * an explicit privacy acknowledgement in the configuration.</p>
 */
public final class CacheFingerprint {

    public record Pack(UUID id, String sha1, String url) {
    }

    private CacheFingerprint() {
    }

    /**
     * @param statuses DISCARDED for a pack the client already has, anything else for a cache miss
     */
    public static long mask(List<Pack> packs, Map<UUID, Boolean> statuses) {
        long mask = 0;
        for (int i = 0; i < packs.size() && i < 63; i++) {
            if (Boolean.TRUE.equals(statuses.get(packs.get(i).id()))) {
                mask |= 1L << i;
            }
        }
        return mask;
    }

    public static boolean isNewDevice(long mask) {
        return mask == 0L;
    }

    public static String fingerprint(long mask, int bits) {
        if (bits <= 0) {
            return "0";
        }
        return Long.toHexString(mask);
    }
}