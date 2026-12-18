package ac.grim.grimac.api.external;

import java.util.Collection;
import java.util.UUID;

/** Test stub matching the patched GrimAC external-check API. */
public interface ExternalCheckApi {

    int MAX_VERBOSE_LENGTH = 512;

    void register(ExternalCheckDefinition definition);

    boolean unregister(String checkId);

    boolean flag(UUID playerId, String checkId, String verbose);

    Collection<ExternalCheckDefinition> getRegisteredChecks();
}