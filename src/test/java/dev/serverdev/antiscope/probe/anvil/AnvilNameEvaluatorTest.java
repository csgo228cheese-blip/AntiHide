package dev.serverdev.antiscope.probe.anvil;

import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.SignalKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnvilNameEvaluatorTest {

    private static final ProbeKey METEOR = new ProbeKey("key.meteor-client.open-gui", "meteor-client",
            "Meteor Client", KeyType.KEYBIND, ModCategory.HACK, Confidence.HIGH, true);

    @Test
    void resolvedNameIsAResolution() {
        assertEquals(SignalKind.RESOLVED, AnvilNameEvaluator.classify(METEOR, "Right Shift"));
        assertEquals(SignalKind.RESOLVED, AnvilNameEvaluator.classify(METEOR, "Meteor Client"));
    }

    @Test
    void rawKeyIsAFilter() {
        assertEquals(SignalKind.RAW_KEY, AnvilNameEvaluator.classify(METEOR, "key.meteor-client.open-gui"));
        assertEquals(SignalKind.RAW_KEY, AnvilNameEvaluator.classify(METEOR,
                "key.meteor-client.open-gui (unresolved)"));
    }

    @Test
    void blankAndMissingReplies() {
        assertEquals(SignalKind.BLANK, AnvilNameEvaluator.classify(METEOR, ""));
        assertEquals(SignalKind.BLANK, AnvilNameEvaluator.classify(METEOR, "   "));
        assertEquals(SignalKind.NO_REPLY, AnvilNameEvaluator.classify(METEOR, null));
    }

    @Test
    void fallbackTextIsNotAResolution() {
        assertEquals(SignalKind.FALLBACK, AnvilNameEvaluator.classify(METEOR, "ah1234", "ah1234"));
    }
}