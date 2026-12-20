package dev.serverdev.antiscope.eval;

import java.util.List;
import java.util.Set;

public record Classification(ClientClass clientClass, List<Evidence> evidence, Set<String> mods,
                             int score, String detail) {

    public Classification {
        evidence = List.copyOf(evidence);
        mods = Set.copyOf(mods);
    }
}