package dev.serverdev.antiscope.eval;

import dev.serverdev.antiscope.keys.KeyCatalog;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.policy.ModPolicy;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.SignalKind;
import dev.serverdev.antiscope.probe.passive.BrandNormalizer;
import dev.serverdev.antiscope.probe.passive.BrandNormalizer.BrandVerdict;
import dev.serverdev.antiscope.probe.passive.ModChannels;
import dev.serverdev.antiscope.session.PackState;
import dev.serverdev.antiscope.session.SessionSnapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure classifier: turns a client profile into one {@link ClientClass} with the evidence that
 * produced it. No Bukkit, no time, no state — every rule is testable in isolation.
 *
 * <p>Two independent signals are required before a cheat client is confirmed: a single resolved
 * key can be a stale catalogue entry or a mod that merely shares a key name. A detected
 * translation filter is an evasion signal and outranks a confirmation, but it never erases the
 * mods that were resolved anyway.</p>
 */
public final class ClientClassifier {

    private static final String CONTROL_MOD = "control";

    private ClientClassifier() {
    }

    public static Classification classify(SessionSnapshot snapshot, KeyCatalog catalog) {
        return classify(snapshot, catalog, ModPolicy.empty(), BrandPolicy.defaults());
    }

    public static Classification classify(SessionSnapshot snapshot, KeyCatalog catalog, ModPolicy policy) {
        return classify(snapshot, catalog, policy, BrandPolicy.defaults());
    }

    public static Classification classify(SessionSnapshot snapshot, KeyCatalog catalog, ModPolicy policy,
                                          BrandPolicy brandPolicy) {
        if (brandPolicy == null) {
            brandPolicy = BrandPolicy.defaults();
        }
        List<Evidence> evidence = new ArrayList<>();
        Set<String> mods = new LinkedHashSet<>();
        Set<String> resolvedKeyIds = new LinkedHashSet<>();
        boolean evasion = false;
        boolean hackResolved = false;
        boolean disallowedResolved = false;
        int score = 0;

        boolean anyValidReply = false;
        boolean hasNoReply = false;
        boolean hasBlank = false;
        int translationReplies = 0;
        int packShimCount = 0;
        for (KeyObservation observation : snapshot.observations().values()) {
            ProbeKey key = observation.key();
            if (key == null) {
                continue;
            }
            SignalKind kind = observation.kind();
            boolean translationProbe = key.type() == KeyType.TRANSLATE && !CONTROL_MOD.equals(key.mod());
            if (translationProbe) {
                if (kind == SignalKind.PACK_SHIM) {
                    packShimCount++;
                }
                if (kind != SignalKind.NO_REPLY && kind != SignalKind.BLANK) {
                    translationReplies++;
                }
            }
            if (kind.isEvasion()) {
                evasion = true;
                anyValidReply = true;
                evidence.add(new Evidence("filter", key.id() + "=" + kind, 5));
                score += 5;
                continue;
            }
            if (kind == SignalKind.NO_REPLY) {
                hasNoReply = true;
                evidence.add(new Evidence("unresolved", key.id() + "=" + kind, 1));
                score += 1;
                continue;
            }
            if (kind == SignalKind.BLANK) {
                hasBlank = true;
                evidence.add(new Evidence("unresolved", key.id() + "=" + kind, 1));
                score += 1;
                continue;
            }
            anyValidReply = true;
            if (!kind.isResolution() || key.mod().equals(CONTROL_MOD)) {
                continue;
            }
            if (policy.isWhitelisted(key.mod())) {
                // Explicitly allowed mod: its resolved keys are not evidence of anything.
                continue;
            }
            resolvedKeyIds.add(key.id());
            mods.add(key.mod());
            int weight = switch (key.confidence()) {
                case HIGH -> 3;
                case MEDIUM -> 2;
                case LOW -> 1;
            };
            evidence.add(new Evidence(kind == SignalKind.PACK_LABEL ? "pack-label" : "resolved",
                    key.mod() + ":" + key.id(), weight));
            score += weight;
            if (key.category() == ModCategory.HACK) {
                hackResolved = true;
            }
            if (key.category() == ModCategory.DISALLOWED) {
                disallowedResolved = true;
            }
        }

        // A client that sends a server-to-client-only mod channel (for example voicechat:secret)
        // is not running a legitimate implementation of that mod. Legitimate SVC clients only send
        // request_secret, client_state and the group actions.
        boolean channelViolation = !snapshot.channelViolations().isEmpty();
        for (String channel : snapshot.channelViolations().stream().sorted().toList()) {
            evidence.add(new Evidence("channel-direction", channel, 10));
            score += 10;
        }
        // Payloads that only a specific mod sends are passive mod evidence, equal in role to a
        // resolved translation key: whitelisted mods are skipped, blacklist/unlisted policy applies.
        List<ModChannels.PassiveMod> passiveMods = snapshot.passiveMods().values().stream()
                .sorted(Comparator.comparing(ModChannels.PassiveMod::mod))
                .toList();
        for (ModChannels.PassiveMod passive : passiveMods) {
            if (policy.isWhitelisted(passive.mod())) {
                continue;
            }
            mods.add(passive.mod());
            String detail = passive.mod() + ":" + passive.channel()
                    + (passive.version() == null ? "" : " " + passive.version());
            evidence.add(new Evidence("passive-mod", detail, 2));
            score += 2;
        }

        boolean packLoaded = snapshot.pack() == PackState.LOADED;
        // With the shim pack actually applied, every translation probe of an absent mod must
        // answer with its AH_* shim value. No shim at all while the client claims LOADED means
        // the pack was spoofed/bypassed or translations were filtered (ExploitPreventer & co.).
        boolean packSpoofed = packLoaded && translationReplies > 0 && packShimCount == 0;
        // A loaded pack plus no valid sign reply at all (only NO_REPLY/BLANK) means the sign probe
        // surface was blocked (SignShield/OpSec/Autism-Defender style).
        boolean signBlocked = packLoaded && !snapshot.observations().isEmpty() && !anyValidReply;
        // The HTTP endpoint tracked the unique URL of this push and the client never requested it,
        // yet claimed SUCCESSFULLY_LOADED (Meteor ServerSpoof and similar fake pack status).
        boolean packNotDownloaded = packLoaded && snapshot.packDownloadMissing();
        if (packSpoofed) {
            evidence.add(new Evidence("defender", "pack-spoofed", 5));
            score += 5;
        }
        if (signBlocked) {
            evidence.add(new Evidence("defender", "sign-blocked", 5));
            score += 5;
        }
        if (packNotDownloaded) {
            evidence.add(new Evidence("defender", "pack-not-downloaded", 5));
            score += 5;
        }
        boolean defenderEvasion = evasion || packSpoofed || signBlocked || packNotDownloaded;

        BrandVerdict brandVerdict = BrandNormalizer.verdict(snapshot.brand(), brandPolicy.strict(),
                brandPolicy.allow(), brandPolicy.cheat());
        boolean brandCritical = brandVerdict.critical();
        boolean brandAnomaly = !brandCritical && brandAnomaly(snapshot);
        if (brandCritical) {
            evidence.add(new Evidence(brandVerdict == BrandVerdict.KNOWN_CHEAT
                    ? "brand-cheat" : "brand-unexpected",
                    BrandNormalizer.display(snapshot.brand()), 10));
            score += 10;
        } else if (brandAnomaly) {
            evidence.add(new Evidence("brand", BrandNormalizer.display(snapshot.brand()), 2));
            score += 2;
        }
        List<String> modPacks = snapshot.modPacks();
        boolean knownPackSignal = !modPacks.isEmpty();
        if (knownPackSignal) {
            evidence.add(new Evidence("known-packs", String.join(",", modPacks), 2));
            score += 2;
        }
        boolean channelSupport = mods.stream().anyMatch(mod ->
                snapshot.channels().stream().anyMatch(channel -> channel.startsWith(mod + ":")));
        if (channelSupport) {
            evidence.add(new Evidence("channel", "mod channel registered", 2));
            score += 2;
        }
        boolean packBypassed = snapshot.pack() == PackState.BYPASSED || snapshot.pack() == PackState.FAILED;
        if (packBypassed) {
            evidence.add(new Evidence("pack", snapshot.pack().name().toLowerCase(), 2));
            score += 2;
        }

        int independentSignals = resolvedKeyIds.size()
                + ((brandCritical || brandAnomaly) ? 1 : 0)
                + (knownPackSignal ? 1 : 0)
                + (channelSupport ? 1 : 0);

        ClientClass clientClass;
        if (defenderEvasion) {
            clientClass = ClientClass.EVASION;
        } else if (brandCritical || channelViolation) {
            clientClass = ClientClass.CONFIRMED_CHEAT;
        } else if (hackResolved && independentSignals >= 2) {
            clientClass = ClientClass.CONFIRMED_CHEAT;
        } else if (disallowedResolved) {
            clientClass = ClientClass.CONFIRMED_MOD;
        } else if (brandAnomaly || packBypassed || (!anyValidReply && (hasNoReply || hasBlank))) {
            clientClass = ClientClass.SUSPICIOUS;
        } else if (!mods.isEmpty()) {
            clientClass = ClientClass.LIKELY_MOD;
        } else {
            clientClass = ClientClass.CLEAN;
        }

        boolean blacklisted = mods.stream().anyMatch(mod -> policy.blacklistEntry(mod) != null);
        boolean unlisted = policy.whitelistEnabled() && mods.stream().anyMatch(mod -> !policy.isWhitelisted(mod));
        for (String mod : mods) {
            if (policy.blacklistEntry(mod) != null) {
                evidence.add(new Evidence("blacklist", mod, 4));
                score += 4;
            } else if (policy.whitelistEnabled() && !policy.isWhitelisted(mod)) {
                evidence.add(new Evidence("not-whitelisted", mod, 2));
                score += 2;
            }
        }
        if (blacklisted && clientClass != ClientClass.EVASION) {
            clientClass = ClientClass.CONFIRMED_CHEAT;
        } else if (unlisted && clientClass != ClientClass.EVASION && clientClass != ClientClass.CONFIRMED_CHEAT
                && clientClass != ClientClass.CONFIRMED_MOD) {
            clientClass = ClientClass.CONFIRMED_MOD;
        }

        String detail = "mods=" + mods + " signals=" + independentSignals + " score=" + score;
        return new Classification(clientClass, evidence, mods, score, detail);
    }

    private static boolean brandAnomaly(SessionSnapshot snapshot) {
        String brand = snapshot.brand();
        return BrandNormalizer.spoofsVanillaWithFabric(brand, snapshot.channels())
                || BrandNormalizer.isKnownClientSpoof(brand)
                || BrandNormalizer.channelContradiction(brand, snapshot.channels());
    }
}