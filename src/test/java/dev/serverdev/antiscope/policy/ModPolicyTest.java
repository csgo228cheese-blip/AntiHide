package dev.serverdev.antiscope.policy;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModPolicyTest {

    @Test
    void blacklistEntryCarriesActionAndDuration() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("blacklist", List.of(Map.of(
                "mod", "Meteor-Client",
                "reason", "Cheat client",
                "action", "BAN",
                "duration", "30d")));

        ModPolicy policy = ModPolicy.load(yaml);

        ModPolicy.BlacklistEntry entry = policy.blacklistEntry("meteor-client");
        assertNotNull(entry);
        assertEquals(ModPolicy.Action.BAN, entry.action());
        assertEquals("30d", entry.duration());
        assertEquals(ModPolicy.Action.BAN, policy.evaluate(Set.of("meteor-client")).highestAction());
    }

    @Test
    void strictWhitelistFlagsUnlistedMods() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("whitelist.enabled", true);
        yaml.set("whitelist.action", "KICK");
        yaml.set("whitelist.allowed", List.of("voicechat", "sodium"));

        ModPolicy policy = ModPolicy.load(yaml);
        ModPolicy.Decision decision = policy.evaluate(Set.of("voicechat", "meteor-client"));

        assertEquals(1, decision.violations().size());
        assertEquals("meteor-client", decision.violations().get(0).mod());
        assertEquals(ModPolicy.Action.KICK, decision.highestAction());
        assertTrue(decision.violations().get(0).whitelist());
    }

    @Test
    void whitelistDisabledFlagsNothingElse() {
        ModPolicy policy = ModPolicy.empty().withWhitelistEnabled(false);

        assertFalse(policy.evaluate(Set.of("meteor-client", "voicechat")).hasViolation());
    }

    @Test
    void blacklistWinsOverWhitelist() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("whitelist.enabled", true);
        yaml.set("whitelist.allowed", List.of("meteor-client"));
        yaml.set("blacklist", List.of(Map.of("mod", "meteor-client", "action", "BAN")));

        ModPolicy policy = ModPolicy.load(yaml);
        ModPolicy.Decision decision = policy.evaluate(Set.of("meteor-client"));

        assertEquals(1, decision.violations().size());
        assertFalse(decision.violations().get(0).whitelist());
        assertEquals(ModPolicy.Action.BAN, decision.highestAction());
    }

    @Test
    void highestActionAcrossViolations() {
        ModPolicy policy = ModPolicy.empty()
                .addBlacklist("meteor-client", ModPolicy.Action.ALERT, "", "cheat")
                .addBlacklist("freecam", ModPolicy.Action.BAN, "7d", "not allowed")
                .withWhitelistEnabled(true)
                .addWhitelist("voicechat");

        ModPolicy.Decision decision = policy.evaluate(Set.of("meteor-client", "freecam", "sodium"));

        assertEquals(ModPolicy.Action.BAN, decision.highestAction());
        assertEquals(3, decision.violations().size());
    }

    @Test
    void savesAndLoads(@TempDir Path dir) {
        ModPolicy policy = ModPolicy.empty()
                .withWhitelistEnabled(true)
                .addWhitelist("voicechat")
                .addBlacklist("meteor-client", ModPolicy.Action.BAN, "30d", "Cheat client");

        Path file = dir.resolve("mods.yml");
        policy.save(file.toFile());
        ModPolicy loaded = ModPolicy.load(YamlConfiguration.loadConfiguration(file.toFile()));

        assertTrue(loaded.whitelistEnabled());
        assertTrue(loaded.isWhitelisted("voicechat"));
        assertEquals(ModPolicy.Action.BAN, loaded.blacklistEntry("meteor-client").action());
        assertEquals("30d", loaded.blacklistEntry("meteor-client").duration());
        assertEquals("Cheat client", loaded.blacklistEntry("meteor-client").reason());
    }

    @Test
    void invalidActionFallsBackToAlert() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("blacklist", List.of(Map.of("mod", "x", "action", "NUKE")));

        assertEquals(ModPolicy.Action.ALERT, ModPolicy.load(yaml).blacklistEntry("x").action());
        assertNull(ModPolicy.empty().blacklistEntry("x"));
    }
}