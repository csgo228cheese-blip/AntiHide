package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.session.PackState;

public final class PackShimState {

    private PackShimState() {
    }

    public static PackState next(PackState current, PackStatus status) {
        if (current == PackState.LOADED) {
            return PackState.LOADED;
        }
        return switch (status) {
            case ACCEPTED, DOWNLOADED -> PackState.WAITING;
            case SUCCESSFULLY_LOADED -> PackState.LOADED;
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, DISCARDED, TIMEOUT -> PackState.BYPASSED;
            case FAILED_RELOAD -> PackState.FAILED;
        };
    }
}