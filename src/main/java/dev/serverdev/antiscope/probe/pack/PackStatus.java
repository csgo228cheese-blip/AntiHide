package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.session.PackState;

/**
 * Pure state machine of one pack probe: the status the client reports, and what it means.
 */
public enum PackStatus {
    ACCEPTED,
    DOWNLOADED,
    SUCCESSFULLY_LOADED,
    DECLINED,
    FAILED_DOWNLOAD,
    INVALID_URL,
    FAILED_RELOAD,
    DISCARDED,
    TIMEOUT;

    public static PackStatus from(com.github.retrooper.packetevents.wrapper.play.client
                                          .WrapperPlayClientResourcePackStatus.Result result) {
        return switch (result) {
            case ACCEPTED -> ACCEPTED;
            case DOWNLOADED -> DOWNLOADED;
            case SUCCESSFULLY_LOADED -> SUCCESSFULLY_LOADED;
            case DECLINED -> DECLINED;
            case FAILED_DOWNLOAD -> FAILED_DOWNLOAD;
            case INVALID_URL -> INVALID_URL;
            case FAILED_RELOAD -> FAILED_RELOAD;
            case DISCARDED -> DISCARDED;
        };
    }
}