package dev.serverdev.antiscope.probe.sign;

import com.github.retrooper.packetevents.util.Vector3i;
import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.SignalKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignResponseEvaluatorTest {

    private static final ProbeKey METEOR = new ProbeKey("key.meteor-client.open-gui", "meteor-client",
            "Meteor Client", KeyType.KEYBIND, ModCategory.HACK, Confidence.HIGH, true);
    private static final ProbeKey AURA = new ProbeKey("descriptions.combat.aura", "thunderhack",
            "ThunderHack", KeyType.TRANSLATE, ModCategory.HACK, Confidence.HIGH, true);
    private static final ProbeKey SODIUM = new ProbeKey("sodium.option_impact.low", "sodium",
            "Sodium", KeyType.TRANSLATE, ModCategory.UTILITY, Confidence.HIGH, true);

    @Test
    void classifiesRawKeyFallbackAndTranslation() {
        assertEquals(SignalKind.FALLBACK, SignResponseEvaluator.classifyReply(METEOR,
                "key.meteor-client.open-gui", "fb123"));
        assertEquals(SignalKind.RAW_KEY, SignResponseEvaluator.classifyReply(AURA,
                "descriptions.combat.aura", "fb123"));
        assertEquals(SignalKind.FALLBACK, SignResponseEvaluator.classifyReply(METEOR, "fb123", "fb123"));
        assertEquals(SignalKind.RESOLVED, SignResponseEvaluator.classifyReply(SODIUM, "Low", "fb123"));
    }

    @Test
    void blankAndMissingReplies() {
        assertEquals(SignalKind.BLANK, SignResponseEvaluator.classifyReply(METEOR, "   ", "fb123"));
        assertEquals(SignalKind.BLANK, SignResponseEvaluator.classifyReply(METEOR, "", "fb123"));
        assertEquals(SignalKind.NO_REPLY, SignResponseEvaluator.classifyReply(METEOR, null, "fb123"));
    }

    @Test
    void replyContainingTheIdIsNotAResolution() {
        assertEquals(SignalKind.RAW_KEY, SignResponseEvaluator.classifyReply(AURA,
                "%s[descriptions.combat.aura]", "fb123"));
        assertEquals(SignalKind.FALLBACK, SignResponseEvaluator.classifyReply(METEOR,
                "fb123 (extra)", "fb123"));
    }

    @Test
    void controlLineDetectsFilter() {
        SignBatch batch = new SignBatch(new Vector3i(0, 64, 0), List.of(METEOR, SODIUM), "nonce1234",
                List.of("fb1", "fb2"), 100);
        String[] lines = {"fb1", "fb2", "fb3", "nonce1234"};

        List<KeyObservation> observations = SignResponseEvaluator.evaluate(batch, lines, "key.forward", 42);

        assertEquals(2, observations.size());
        assertTrue(observations.stream().allMatch(o -> o.kind() == SignalKind.FILTERED_CONTROL));
    }

    @Test
    void cleanControlLineKeepsPerKeySignals() {
        SignBatch batch = new SignBatch(new Vector3i(0, 64, 0), List.of(AURA, SODIUM), "nonce1234",
                List.of("fb1", "fb2"), 100);
        String[] lines = {"descriptions.combat.aura", "Low", "", "nonce1234"};

        List<KeyObservation> observations = SignResponseEvaluator.evaluate(batch, lines, "W", 42);

        assertEquals(SignalKind.RAW_KEY, observations.get(0).kind());
        assertEquals(SignalKind.RESOLVED, observations.get(1).kind());
    }

    @Test
    void batchMatchesOnlyWithNonceAndPosition() {
        SignBatch batch = new SignBatch(new Vector3i(10, 64, -3), List.of(METEOR, SODIUM), "nonce1234",
                List.of("fb1", "fb2"), 100);

        assertTrue(batch.matches(new Vector3i(10, 64, -3),
                new String[]{"a", "b", "nonce1234", ""}));
        assertFalse(batch.matches(new Vector3i(10, 64, -2),
                new String[]{"a", "b", "nonce1234", ""}));
        assertFalse(batch.matches(new Vector3i(10, 64, -3),
                new String[]{"a", "b", "other", ""}));
        assertFalse(batch.matches(new Vector3i(10, 64, -3),
                new String[]{"a", "b"}));
        // A reply that still carries the nonce in the fourth line belongs to another batch shape.
        assertFalse(batch.matches(new Vector3i(10, 64, -3),
                new String[]{"a", "b", "c", "nonce1234"}));
    }

    @Test
    void singleKeyBatchHasTheNonceInTheSecondLine() {
        SignBatch batch = new SignBatch(new Vector3i(10, 64, -3), List.of(METEOR), "nonce1234",
                List.of("fb1"), 100);

        assertTrue(batch.matches(new Vector3i(10, 64, -3),
                new String[]{"a", "nonce1234", "", ""}));
    }

    @Test
    void observationKeepsTickAndReply() {
        SignBatch batch = new SignBatch(new Vector3i(0, 0, 0), List.of(SODIUM), "n",
                List.of("fb"), 10);
        List<KeyObservation> observations = SignResponseEvaluator.evaluate(batch,
                new String[]{"Low", "", "", "n"}, "W", 7);

        assertEquals(7, observations.get(0).tick());
        assertEquals("Low", observations.get(0).reply());
        assertEquals(SODIUM, observations.get(0).key());
    }
}