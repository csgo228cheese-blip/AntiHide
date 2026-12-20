package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.session.PackState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackShimStateTest {

    @Test
    void statusTransitions() {
        assertEquals(PackState.WAITING, PackShimState.next(PackState.NOT_USED, PackStatus.ACCEPTED));
        assertEquals(PackState.WAITING, PackShimState.next(PackState.WAITING, PackStatus.DOWNLOADED));
        assertEquals(PackState.LOADED, PackShimState.next(PackState.WAITING, PackStatus.SUCCESSFULLY_LOADED));
        assertEquals(PackState.BYPASSED, PackShimState.next(PackState.WAITING, PackStatus.DECLINED));
        assertEquals(PackState.BYPASSED, PackShimState.next(PackState.WAITING, PackStatus.FAILED_DOWNLOAD));
        assertEquals(PackState.BYPASSED, PackShimState.next(PackState.WAITING, PackStatus.DISCARDED));
        assertEquals(PackState.BYPASSED, PackShimState.next(PackState.WAITING, PackStatus.INVALID_URL));
        assertEquals(PackState.FAILED, PackShimState.next(PackState.WAITING, PackStatus.FAILED_RELOAD));
    }

    @Test
    void loadedIsNotDowngradedByLateAccepted() {
        assertEquals(PackState.LOADED, PackShimState.next(PackState.LOADED, PackStatus.ACCEPTED));
        assertEquals(PackState.LOADED, PackShimState.next(PackState.LOADED, PackStatus.DOWNLOADED));
    }

    @Test
    void timeoutMarksBypassed() {
        assertEquals(PackState.BYPASSED, PackShimState.next(PackState.WAITING, PackStatus.TIMEOUT));
        assertEquals(PackState.BYPASSED, PackShimState.next(PackState.NOT_USED, PackStatus.TIMEOUT));
    }

    @Test
    void loadedIsTerminal() {
        assertEquals(PackState.LOADED, PackShimState.next(PackState.LOADED, PackStatus.FAILED_DOWNLOAD));
    }
}