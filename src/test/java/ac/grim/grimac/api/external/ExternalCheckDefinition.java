package ac.grim.grimac.api.external;

/** Test stub matching the patched GrimAC definition record. */
public record ExternalCheckDefinition(String id, String name, String description, String configName,
                                      String alternativeName, double setback, double decay,
                                      boolean experimental) {
}