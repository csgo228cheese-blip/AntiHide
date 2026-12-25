package dev.serverdev.antiscope.eval;

import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.policy.ModPolicy;
import dev.serverdev.antiscope.keys.KeyCatalog;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.SignalKind;
import dev.serverdev.antiscope.probe.passive.BrandNormalizer;
import dev.serverdev.antiscope.probe.passive.KnownPacks;
import dev.serverdev.antiscope.probe.passive.ModChannels;
import dev.serverdev.antiscope.session.PackState;
import dev.serverdev.antiscope.session.SessionSnapshot;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientClassifierTest {

    private static final ProbeKey METEOR = new ProbeKey("key.meteor-client.open-gui", "meteor-client",
            "Meteor Client", KeyType.KEYBIND, ModCategory.HACK, Confidence.HIGH, true);
    private static final ProbeKey METEOR_2 = new ProbeKey("key.category.meteor-client.meteor-client",
            "meteor-client", "Meteor Client", KeyType.TRANSLATE, ModCategory.HACK, Confidence.HIGH, true);
    private static final ProbeKey FREECAM = new ProbeKey("key.freecam.toggle", "freecam", "Freecam",
            KeyType.KEYBIND, ModCategory.DISALLOWED, Confidence.HIGH, true);
    private static final ProbeKey SODIUM = new ProbeKey("sodium.option_impact.low", "sodium", "Sodium",
            KeyType.TRANSLATE, ModCategory.UTILITY, Confidence.HIGH, true);
    private static final ProbeKey CONTROL = new ProbeKey("key.forward", "control", "Control",
            KeyType.KEYBIND, ModCategory.INFO, Confidence.HIGH, false);

    private static SessionSnapshot snapshot(Map<String, KeyObservation> observations, String brand,
                                            Set<String> channels, List<String> modPacks, PackState pack) {
        KnownPacks packs = KnownPacks.of(modPacks.stream()
                .map(value -> {
                    String[] parts = value.split(":", 2);
                    return new KnownPacks.Pack(parts[0], parts.length > 1 ? parts[1] : "x", "1");
                })
                .toList());
        return new SessionSnapshot(UUID.randomUUID(), "Steve", brand, channels, packs,
                observations, pack, 0, 100, 1);
    }

    private static SessionSnapshot withPassive(SessionSnapshot base,
                                               Map<String, ModChannels.PassiveMod> passiveMods,
                                               Set<String> channelViolations) {
        return new SessionSnapshot(base.uuid(), base.name(), base.brand(), base.channels(),
                base.knownPacks(), base.observations(), base.pack(), base.joinedAtTick(), base.nowTick(),
                base.probedBatches(), base.packDownloadMissing(), passiveMods, channelViolations);
    }

    private static ModChannels.PassiveMod passiveVoicechat() {
        return new ModChannels.PassiveMod(ModChannels.VOICECHAT, "Simple Voice Chat", "compat=28",
                "voicechat:request_secret");
    }

    private static Map<String, KeyObservation> obs(KeyObservation... observations) {
        Map<String, KeyObservation> map = new LinkedHashMap<>();
        for (KeyObservation observation : observations) {
            map.put(observation.key().id(), observation);
        }
        return map;
    }

    @Test
    void meteorTwoSignalsIsConfirmedCheat() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RESOLVED, "Right Shift", 10)),
                "fabric", Set.of("meteor-client:main", "fabric:registry"), List.of(), PackState.NOT_USED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.CONFIRMED_CHEAT, result.clientClass());
        assertTrue(result.mods().contains("meteor-client"));
    }

    @Test
    void secondResolvedKeyIsASecondSignal() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RESOLVED, "Right Shift", 10),
                new KeyObservation(METEOR_2, SignalKind.RESOLVED, "Meteor", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);

        assertEquals(ClientClass.CONFIRMED_CHEAT, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void singleResolvedKeyIsLikelyModNotConfirmed() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RESOLVED, "Right Shift", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.LIKELY_MOD, result.clientClass());
        assertTrue(result.mods().contains("meteor-client"));
    }

    @Test
    void freecamResolvedIsConfirmedMod() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(FREECAM, SignalKind.RESOLVED, "F", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);

        assertEquals(ClientClass.CONFIRMED_MOD, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void utilityResolvedIsNotConfirmed() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(SODIUM, SignalKind.RESOLVED, "Low", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);

        assertEquals(ClientClass.LIKELY_MOD, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void rawKeyIsEvasion() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RAW_KEY, "key.meteor-client.open-gui", 10)),
                "vanilla", Set.of(), List.of(), PackState.NOT_USED);

        assertEquals(ClientClass.EVASION, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void filteredControlIsEvasionEvenWithResolvedMods() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.FILTERED_CONTROL, "key.forward", 10),
                new KeyObservation(METEOR_2, SignalKind.FILTERED_CONTROL, "key.forward", 10)),
                "vanilla", Set.of(), List.of(), PackState.NOT_USED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());
        assertEquals(ClientClass.EVASION, result.clientClass());
    }

    @Test
    void noReplyAndBlankAreSuspicious() {
        SessionSnapshot noReply = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.NO_REPLY, "", 10)),
                "fabric", Set.of(), List.of(), PackState.NOT_USED);
        assertEquals(ClientClass.SUSPICIOUS, ClientClassifier.classify(noReply, KeyCatalog.builtIn()).clientClass());

        SessionSnapshot blank = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.BLANK, "", 10)),
                "fabric", Set.of(), List.of(), PackState.NOT_USED);
        assertEquals(ClientClass.SUSPICIOUS, ClientClassifier.classify(blank, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void packBypassIsSuspicious() {
        SessionSnapshot snapshot = snapshot(obs(), "fabric", Set.of(), List.of(), PackState.BYPASSED);

        assertEquals(ClientClass.SUSPICIOUS, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void whitelistedModIsIgnored() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(SODIUM, SignalKind.RESOLVED, "Low", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);
        ModPolicy policy = ModPolicy.empty().withWhitelistEnabled(true).addWhitelist("sodium");

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn(), policy);

        assertEquals(ClientClass.CLEAN, result.clientClass());
        assertTrue(result.mods().isEmpty());
    }

    @Test
    void blacklistedModEscalatesToOneKey() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RESOLVED, "Right Shift", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);
        ModPolicy policy = ModPolicy.empty().addBlacklist("meteor-client", ModPolicy.Action.BAN, "30d", "cheat");

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn(), policy);

        assertEquals(ClientClass.CONFIRMED_CHEAT, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("blacklist")));
    }

    @Test
    void whitelistViolationIsConfirmedMod() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(SODIUM, SignalKind.RESOLVED, "Low", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);
        ModPolicy policy = ModPolicy.empty().withWhitelistEnabled(true);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn(), policy);

        assertEquals(ClientClass.CONFIRMED_MOD, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("not-whitelisted")));
    }
    @Test
    void vanillaIsClean() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(CONTROL, SignalKind.RESOLVED, "W", 10),
                new KeyObservation(METEOR, SignalKind.FALLBACK, "abc123", 10),
                new KeyObservation(SODIUM, SignalKind.FALLBACK, "abc124", 10)),
                "vanilla", Set.of(), List.of(), PackState.NOT_USED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());
        assertEquals(ClientClass.CLEAN, result.clientClass());
        assertTrue(result.mods().isEmpty());
    }

    @Test
    void vanillaBrandWithFabricChannelsIsSuspicious() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(CONTROL, SignalKind.RESOLVED, "W", 10)),
                "vanilla", Set.of("fabric:registry"), List.of(), PackState.NOT_USED);

        assertEquals(ClientClass.SUSPICIOUS, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void knownModPackIsASecondSignal() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RESOLVED, "Right Shift", 10)),
                "fabric", Set.of("fabric:registry"), List.of("meteor-client:packs"), PackState.NOT_USED);

        assertEquals(ClientClass.CONFIRMED_CHEAT, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void loadedPackWithoutShimRepliesIsDefenderEvasion() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR_2, SignalKind.FALLBACK, "abc123", 10),
                new KeyObservation(SODIUM, SignalKind.FALLBACK, "abc124", 10),
                new KeyObservation(CONTROL, SignalKind.PACK_LABEL, "W", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.LOADED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.EVASION, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("defender")
                && e.detail().equals("pack-spoofed")));
        assertTrue(result.evidence().stream().noneMatch(e -> e.detail().equals("sign-blocked")));
    }

    @Test
    void loadedPackWithoutDownloadRequestIsDefenderEvasion() {
        SessionSnapshot base = snapshot(obs(), "fabric", Set.of("fabric:registry"), List.of(),
                PackState.LOADED);
        SessionSnapshot snapshot = new SessionSnapshot(base.uuid(), base.name(), base.brand(),
                base.channels(), base.knownPacks(), base.observations(), base.pack(),
                base.joinedAtTick(), base.nowTick(), base.probedBatches(), true);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.EVASION, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("defender")
                && e.detail().equals("pack-not-downloaded")));
    }

    @Test
    void loadedPackWithVerifiedDownloadIsNotFlagged() {
        SessionSnapshot base = snapshot(obs(), "fabric", Set.of("fabric:registry"), List.of(),
                PackState.LOADED);
        SessionSnapshot snapshot = new SessionSnapshot(base.uuid(), base.name(), base.brand(),
                base.channels(), base.knownPacks(), base.observations(), base.pack(),
                base.joinedAtTick(), base.nowTick(), base.probedBatches(), false);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertTrue(result.evidence().stream().noneMatch(e -> e.kind().equals("defender")));
        assertTrue(result.clientClass() != ClientClass.EVASION);
    }

    @Test
    void loadedPackWithShimReplyIsNotSpoofed() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR_2, SignalKind.PACK_SHIM, "AH_METEOR", 10),
                new KeyObservation(SODIUM, SignalKind.PACK_LABEL, "Low", 10),
                new KeyObservation(CONTROL, SignalKind.PACK_LABEL, "W", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.LOADED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertTrue(result.evidence().stream().noneMatch(e -> e.kind().equals("defender")));
        assertTrue(result.clientClass() != ClientClass.EVASION);
    }

    @Test
    void loadedPackWithNoValidSignReplyIsSignBlocked() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR_2, SignalKind.NO_REPLY, "", 10),
                new KeyObservation(SODIUM, SignalKind.NO_REPLY, "", 10)),
                "fabric", Set.of("fabric:registry"), List.of(), PackState.LOADED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.EVASION, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("defender")
                && e.detail().equals("sign-blocked")));
        assertTrue(result.evidence().stream().noneMatch(e -> e.detail().equals("pack-spoofed")));
    }

    @Test
    void noReplyWithoutLoadedPackStaysSuspicious() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(METEOR_2, SignalKind.NO_REPLY, "", 10)),
                "fabric", Set.of(), List.of(), PackState.NOT_USED);

        assertEquals(ClientClass.SUSPICIOUS, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void controlKeyModIsIgnored() {
        SessionSnapshot snapshot = snapshot(obs(
                new KeyObservation(CONTROL, SignalKind.RESOLVED, "W", 10)),
                "vanilla", Set.of(), List.of(), PackState.NOT_USED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());
        assertEquals(ClientClass.CLEAN, result.clientClass());
        assertTrue(result.mods().isEmpty());
    }

    @Test
    void knownCheatBrandAloneIsConfirmedCheat() {
        SessionSnapshot snapshot = snapshot(obs(), "CumClient", Set.of(), List.of(), PackState.NOT_USED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.CONFIRMED_CHEAT, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("brand-cheat")
                && e.detail().equals("CumClient")));
    }

    @Test
    void unexpectedBrandAloneIsConfirmedCheat() {
        SessionSnapshot snapshot = snapshot(obs(), "TotallyCustomClient", Set.of(), List.of(), PackState.NOT_USED);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.CONFIRMED_CHEAT, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("brand-unexpected")
                && e.detail().equals("TotallyCustomClient")));
    }

    @Test
    void vanillaAndLoaderBrandsStayClean() {
        for (String brand : List.of("vanilla", "fabric", "forge", "neoforge", "quilt", "fml,forge")) {
            SessionSnapshot snapshot = snapshot(obs(), brand, Set.of(), List.of(), PackState.NOT_USED);
            Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());
            assertEquals(ClientClass.CLEAN, result.clientClass(), brand);
        }
    }

    @Test
    void nonStrictBrandPolicyOnlyFlagsCheatWords() {
        BrandPolicy lenient = new BrandPolicy(false, BrandNormalizer.DEFAULT_ALLOWED,
                BrandNormalizer.DEFAULT_CHEAT);
        SessionSnapshot custom = snapshot(obs(), "TotallyCustomClient", Set.of(), List.of(), PackState.NOT_USED);
        assertEquals(ClientClass.CLEAN, ClientClassifier.classify(custom, KeyCatalog.builtIn(),
                ModPolicy.empty(), lenient).clientClass());

        SessionSnapshot cheat = snapshot(obs(), "CumClient", Set.of(), List.of(), PackState.NOT_USED);
        assertEquals(ClientClass.CONFIRMED_CHEAT, ClientClassifier.classify(cheat, KeyCatalog.builtIn(),
                ModPolicy.empty(), lenient).clientClass());
    }

    @Test
    void passiveModIsLikelyModWithVersionEvidence() {
        SessionSnapshot base = snapshot(obs(), "vanilla", Set.of(), List.of(), PackState.NOT_USED);
        SessionSnapshot snapshot = withPassive(base,
                Map.of(ModChannels.VOICECHAT, passiveVoicechat()), Set.of());

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.LIKELY_MOD, result.clientClass());
        assertTrue(result.mods().contains(ModChannels.VOICECHAT));
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("passive-mod")
                && e.detail().contains("voicechat:request_secret")
                && e.detail().contains("compat=28")));
    }

    @Test
    void whitelistedPassiveModIsIgnored() {
        SessionSnapshot base = snapshot(obs(), "vanilla", Set.of(), List.of(), PackState.NOT_USED);
        SessionSnapshot snapshot = withPassive(base,
                Map.of(ModChannels.VOICECHAT, passiveVoicechat()), Set.of());
        ModPolicy policy = ModPolicy.empty().withWhitelistEnabled(true).addWhitelist(ModChannels.VOICECHAT);

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn(), policy);

        assertEquals(ClientClass.CLEAN, result.clientClass());
        assertTrue(result.mods().isEmpty());
        assertTrue(result.evidence().stream().noneMatch(e -> e.kind().equals("passive-mod")));
    }

    @Test
    void unlistedPassiveModViolatesStrictWhitelist() {
        SessionSnapshot base = snapshot(obs(), "vanilla", Set.of(), List.of(), PackState.NOT_USED);
        SessionSnapshot snapshot = withPassive(base,
                Map.of(ModChannels.VOICECHAT, passiveVoicechat()), Set.of());
        ModPolicy policy = ModPolicy.empty().withWhitelistEnabled(true).addWhitelist("sodium");

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn(), policy);

        assertEquals(ClientClass.CONFIRMED_MOD, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("not-whitelisted")
                && e.detail().equals(ModChannels.VOICECHAT)));
    }

    @Test
    void blacklistedPassiveModConfirmsCheat() {
        SessionSnapshot base = snapshot(obs(), "vanilla", Set.of(), List.of(), PackState.NOT_USED);
        SessionSnapshot snapshot = withPassive(base,
                Map.of(ModChannels.VOICECHAT, passiveVoicechat()), Set.of());
        ModPolicy policy = ModPolicy.empty().addBlacklist(ModChannels.VOICECHAT,
                ModPolicy.Action.BAN, "", "voice chat is banned");

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn(), policy);

        assertEquals(ClientClass.CONFIRMED_CHEAT, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("blacklist")
                && e.detail().equals(ModChannels.VOICECHAT)));
    }

    @Test
    void serverOnlyChannelSentByClientConfirmsCheat() {
        SessionSnapshot base = snapshot(obs(), "vanilla", Set.of(), List.of(), PackState.NOT_USED);
        SessionSnapshot snapshot = withPassive(base, Map.of(),
                Set.of("voicechat:secret"));

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertEquals(ClientClass.CONFIRMED_CHEAT, result.clientClass());
        assertTrue(result.evidence().stream().anyMatch(e -> e.kind().equals("channel-direction")
                && e.detail().equals("voicechat:secret")));
    }

    @Test
    void translationFilterOutranksChannelViolation() {
        SessionSnapshot base = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RAW_KEY, "key.meteor-client.open-gui", 10)),
                "vanilla", Set.of(), List.of(), PackState.NOT_USED);
        SessionSnapshot snapshot = withPassive(base, Map.of(), Set.of("voicechat:secret"));

        assertEquals(ClientClass.EVASION, ClientClassifier.classify(snapshot, KeyCatalog.builtIn()).clientClass());
    }

    @Test
    void passiveUtilityModDoesNotCompleteASingleHackKey() {
        SessionSnapshot base = snapshot(obs(
                new KeyObservation(METEOR, SignalKind.RESOLVED, "Right Shift", 10)),
                "vanilla", Set.of(), List.of(), PackState.NOT_USED);
        SessionSnapshot snapshot = withPassive(base,
                Map.of(ModChannels.VOICECHAT, passiveVoicechat()), Set.of());

        Classification result = ClientClassifier.classify(snapshot, KeyCatalog.builtIn());

        assertTrue(result.clientClass() != ClientClass.CONFIRMED_CHEAT);
        assertTrue(result.mods().contains("meteor-client"));
        assertTrue(result.mods().contains(ModChannels.VOICECHAT));
    }
}