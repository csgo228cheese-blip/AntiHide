package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.SignalKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackReplyClassifierTest {

    private static final ProbeKey METEOR = new ProbeKey("key.meteor-client.open-gui", "meteor-client",
            "Meteor Client", KeyType.TRANSLATE, ModCategory.HACK, Confidence.HIGH, true);

    @Test
    void shimValueMeansThePackWasApplied() {
        assertEquals(SignalKind.PACK_SHIM, PackReplyClassifier.classify(
                METEOR, ShimStrings.valueFor(METEOR), "fb", true));
    }

    @Test
    void modLabelWinsOverShim() {
        assertEquals(SignalKind.PACK_LABEL, PackReplyClassifier.classify(
                METEOR, "Right Shift", "fb", true));
    }

    @Test
    void rawKeyIsAlwaysAFilter() {
        assertEquals(SignalKind.RAW_KEY, PackReplyClassifier.classify(
                METEOR, "key.meteor-client.open-gui", "fb", true));
        assertEquals(SignalKind.RAW_KEY, PackReplyClassifier.classify(
                METEOR, "key.meteor-client.open-gui", "fb", false));
    }

    @Test
    void withoutPackEveryTranslationIsAResolution() {
        assertEquals(SignalKind.RESOLVED, PackReplyClassifier.classify(METEOR, "Right Shift", "fb", false));
    }

    @Test
    void fallbackAndBlank() {
        assertEquals(SignalKind.FALLBACK, PackReplyClassifier.classify(METEOR, "fb123", "fb123", true));
        assertEquals(SignalKind.BLANK, PackReplyClassifier.classify(METEOR, "  ", "fb", true));
        assertEquals(SignalKind.NO_REPLY, PackReplyClassifier.classify(METEOR, null, "fb", true));
    }
}