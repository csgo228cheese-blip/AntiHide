package dev.serverdev.antiscope.probe.pack;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalhostProbeStateTest {

    @Test
    void localServerStatuses() {
        assertTrue(LocalhostPackProbe.indicatesLocalServer(PackStatus.ACCEPTED));
        assertTrue(LocalhostPackProbe.indicatesLocalServer(PackStatus.DOWNLOADED));
        assertTrue(LocalhostPackProbe.indicatesLocalServer(PackStatus.FAILED_RELOAD));
    }

    @Test
    void vanillaStatuses() {
        assertTrue(LocalhostPackProbe.indicatesNoLocalServer(PackStatus.FAILED_DOWNLOAD));
        assertTrue(LocalhostPackProbe.indicatesNoLocalServer(PackStatus.DECLINED));
        assertTrue(LocalhostPackProbe.indicatesNoLocalServer(PackStatus.TIMEOUT));
        assertFalse(LocalhostPackProbe.indicatesLocalServer(PackStatus.FAILED_DOWNLOAD));
    }

    @Test
    void urlUsesConfiguredPort() {
        assertEquals("http://127.0.0.1:15000/default/img/steve.png", LocalhostPackProbe.url(15000));
        assertEquals("http://127.0.0.1:2555/default/img/steve.png", LocalhostPackProbe.url(2555));
    }

    @Test
    void stateMapping() {
        assertEquals(dev.serverdev.antiscope.session.PackState.LOADED,
                LocalhostPackProbe.toState(PackStatus.DOWNLOADED));
        assertEquals(dev.serverdev.antiscope.session.PackState.BYPASSED,
                LocalhostPackProbe.toState(PackStatus.FAILED_DOWNLOAD));
    }
}