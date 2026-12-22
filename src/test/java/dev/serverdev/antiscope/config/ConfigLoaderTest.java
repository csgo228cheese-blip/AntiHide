package dev.serverdev.antiscope.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {

    @Test
    void defaultsMatchDocumentedValues() {
        AntiScopeConfig config = ConfigLoader.load(new YamlConfiguration());

        assertTrue(config.enabled());
        assertTrue(config.probes().sign().enabled());
        assertTrue(config.probes().sign().onJoin());
        assertEquals(3, config.probes().sign().keysPerSign());
        assertEquals(120, config.probes().sign().timeoutTicks());
        assertEquals("key.forward", config.probes().sign().controlKey());
        assertEquals(PackMode.OFF, config.probes().pack().mode());
        assertEquals(PackProtection.OBFUSCATED, config.probes().pack().protection());
        assertEquals(300, config.probes().pack().waitTimeoutTicks());
        assertFalse(config.probes().anvil().enabled());
        assertFalse(config.probes().localhost().enabled());
        assertFalse(config.fingerprint().cache().enabled());
        assertFalse(config.scoring().punishEnabled());
        assertTrue(config.integrations().grim().enabled());
        assertEquals(100, config.evaluation().joinDelayTicks());
        assertTrue(config.integrations().essentials().enabled());
        assertTrue(config.integrations().essentials().captureNativeBans());
        assertTrue(config.fingerprint().cache().enroll());
    }

    @Test
    void clampsOutOfRangeValues() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.sign.keys-per-sign", 99);
        yaml.set("probes.sign.timeout-ticks", -5);
        yaml.set("evaluation.budget-millis", 500);
        yaml.set("probes.localhost.port", 0);

        AntiScopeConfig config = ConfigLoader.load(yaml);

        assertEquals(3, config.probes().sign().keysPerSign());
        assertEquals(5, config.probes().sign().timeoutTicks());
        assertEquals(20, config.evaluation().budgetMillis());
        assertEquals(1, config.probes().localhost().port());
    }

    @Test
    void cacheRequiresPrivacyAcknowledgement() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("fingerprint.cache.enabled", true);
        yaml.set("fingerprint.cache.acknowledge-privacy", false);

        AntiScopeConfig config = ConfigLoader.load(yaml);

        assertFalse(config.fingerprint().cache().enabled());
        assertTrue(config.warnings().stream().anyMatch(w -> w.contains("acknowledge-privacy")));
    }

    @Test
    void invalidWrapModeFallsBackToPercentS() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.sign.wrap", "NONSENSE");

        assertEquals(WrapMode.PERCENT_S, ConfigLoader.load(yaml).probes().sign().wrap());
    }

    @Test
    void localhostRequiresPackUnlessExplicitlyAllowed() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.localhost.enabled", true);
        yaml.set("probes.pack.mode", "OFF");

        AntiScopeConfig config = ConfigLoader.load(yaml);

        assertFalse(config.probes().localhost().enabled());
        assertTrue(config.warnings().stream().anyMatch(w -> w.contains("probes.localhost")));
    }

    @Test
    void yamlBooleanPackModeIsTolerated() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.pack.mode", false);
        assertEquals(PackMode.OFF, ConfigLoader.load(yaml).probes().pack().mode());

        yaml.set("probes.pack.mode", "JOIN");
        assertEquals(PackMode.JOIN, ConfigLoader.load(yaml).probes().pack().mode());
    }

    @Test
    void signOnJoinIsIndependentFromGlobalSignSwitch() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.sign.enabled", true);
        yaml.set("probes.sign.on-join", false);

        AntiScopeConfig config = ConfigLoader.load(yaml);

        assertTrue(config.probes().sign().enabled());
        assertFalse(config.probes().sign().onJoin());
    }

    @Test
    void invalidPublicUrlIsIgnoredAndReported() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.pack.mode", "JOIN");
        yaml.set("probes.pack.port", 20760);
        yaml.set("probes.pack.public-url", "ftp://bad.example");
        AntiScopeConfig invalid = ConfigLoader.load(yaml);
        assertTrue(invalid.probes().pack().publicUrl().isEmpty());
        assertTrue(invalid.warnings().stream().anyMatch(w -> w.contains("not an http(s) URL")));
    }

    @Test
    void localhostWorksWithPackStealth() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.localhost.enabled", true);
        yaml.set("probes.pack.mode", "JOIN");

        AntiScopeConfig config = ConfigLoader.load(yaml);

        assertTrue(config.probes().localhost().enabled());
        assertTrue(config.warnings().isEmpty());
    }
}