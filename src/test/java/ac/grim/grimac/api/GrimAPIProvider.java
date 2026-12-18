package ac.grim.grimac.api;

/** Test stub for the GrimAC API provider, loaded through the test class loader. */
public final class GrimAPIProvider {

    public static Object api;

    private GrimAPIProvider() {
    }

    public static Object get() {
        return api;
    }
}