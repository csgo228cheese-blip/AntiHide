package dev.serverdev.antiscope.probe;

import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.keys.KeyCatalog;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProbePlanTest {

    @Test
    void firstBatchStartsWithTheControlKey() {
        KeyCatalog catalog = KeyCatalog.builtIn();

        List<List<ProbeKey>> batches = ProbePlan.build(catalog, 48, 3, "key.forward", true);

        ProbeKey control = batches.get(0).get(0);
        assertEquals("key.forward", control.id());
        assertEquals("control", control.mod());
        assertEquals(3, batches.get(0).size());
        assertEquals(1, batches.stream().flatMap(List::stream).filter(k -> k.id().equals("key.forward")).count());
    }

    @Test
    void withoutControlNoSyntheticKeyIsAdded() {
        List<List<ProbeKey>> batches = ProbePlan.build(KeyCatalog.builtIn(), 48, 3, "key.forward", false);

        assertTrue(batches.stream().flatMap(List::stream).noneMatch(k -> k.mod().equals("control")));
    }

    @Test
    void maxKeysCapsThePlanIncludingControl() {
        List<List<ProbeKey>> batches = ProbePlan.build(KeyCatalog.builtIn(), 7, 3, "key.forward", true);

        assertEquals(7, batches.stream().mapToInt(List::size).sum());
        assertTrue(batches.stream().allMatch(batch -> batch.size() <= 3));
    }

    @Test
    void everyBatchHasAtLeastOneProbeKey() {
        List<List<ProbeKey>> batches = ProbePlan.build(KeyCatalog.builtIn(), 1, 3, "key.forward", true);

        assertEquals(1, batches.size());
        assertEquals(1, batches.get(0).size());
        assertEquals("key.forward", batches.get(0).get(0).id());
    }

    @Test
    void emptyCatalogueProducesNoBatches() {
        assertTrue(ProbePlan.build(KeyCatalog.builtIn(), 0, 3, "key.forward", true).isEmpty());
    }

    @Test
    void controlKeyIsResolvedFromTheConfiguredId() {
        ProbeKey control = ProbePlan.controlKey("key.jump");

        assertEquals("key.jump", control.id());
        assertEquals(KeyType.KEYBIND, control.type());
        assertEquals(ModCategory.INFO, control.category());
        assertEquals(Confidence.HIGH, control.confidence());
    }
}