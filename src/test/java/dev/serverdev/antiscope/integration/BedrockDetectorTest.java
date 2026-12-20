package dev.serverdev.antiscope.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BedrockDetectorTest {

    @Test
    void dotAndStarPrefixesAreBedrock() {
        assertTrue(BedrockDetector.isBedrockName(".Steve"));
        assertTrue(BedrockDetector.isBedrockName("*Alex"));
        assertFalse(BedrockDetector.isBedrockName("Steve"));
        assertFalse(BedrockDetector.isBedrockName(null));
    }

    @Test
    void uuidWithZeroMajorBitsIsBedrock() {
        assertTrue(BedrockDetector.isBedrockUuid(new UUID(0L, 12345L)));
        assertFalse(BedrockDetector.isBedrockUuid(UUID.randomUUID()));
        assertFalse(BedrockDetector.isBedrockUuid(null));
    }
}