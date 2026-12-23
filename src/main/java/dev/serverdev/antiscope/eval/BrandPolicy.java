package dev.serverdev.antiscope.eval;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.probe.passive.BrandNormalizer;

import java.util.List;

/**
 * Brand rules used by the classifier: the allow list of vanilla/loaders/known clients, the cheat
 * brand words and whether any other non-empty brand is treated as a cheat client.
 */
public record BrandPolicy(boolean strict, List<String> allow, List<String> cheat) {

    public BrandPolicy {
        allow = List.copyOf(allow == null ? List.of() : allow);
        cheat = List.copyOf(cheat == null ? List.of() : cheat);
    }

    public static BrandPolicy defaults() {
        return new BrandPolicy(true, BrandNormalizer.DEFAULT_ALLOWED, BrandNormalizer.DEFAULT_CHEAT);
    }

    public static BrandPolicy from(AntiScopeConfig.Brand brand) {
        if (brand == null) {
            return defaults();
        }
        return new BrandPolicy(brand.strict(), brand.allow(), brand.cheat());
    }
}
