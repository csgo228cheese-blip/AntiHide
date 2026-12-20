package dev.serverdev.antiscope.integration;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Reflection bridge to the AntiCheat external-check API (the ServerDev GrimAC fork).
 *
 * <p>AntiScope is standalone and AntiCheat is optional, so a compile-time dependency would make the
 * released jar require a specific anticheat build. The bridge loads the API through the AntiCheat
 * plugin class loader, verifies it implements {@code ExternalCheckApi}, registers the single
 * {@code antiscope} check and forwards flags. Without the API the integration stays inactive and
 * AntiScope keeps its own alerts.</p>
 */
final class GrimBridge {

    private static final String PROVIDER_CLASS = "ac.grim.grimac.api.GrimAPIProvider";
    private static final String API_CLASS = "ac.grim.grimac.api.external.ExternalCheckApi";
    private static final String DEFINITION_CLASS = "ac.grim.grimac.api.external.ExternalCheckDefinition";

    static final int MAX_VERBOSE = 512;

    private final ClassLoader anticheatClassLoader;
    private final Logger logger;
    private final Set<String> registered = new LinkedHashSet<>();
    private final Set<String> reportedFailures = new LinkedHashSet<>();

    private Object api;
    private Method flagMethod;
    private Method unregisterMethod;

    GrimBridge(ClassLoader anticheatClassLoader, Logger logger) {
        this.anticheatClassLoader = Objects.requireNonNull(anticheatClassLoader, "anticheatClassLoader");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    boolean activate(GrimCheck check) throws ReflectiveOperationException {
        Class<?> providerClass = Class.forName(PROVIDER_CLASS, true, anticheatClassLoader);
        Object candidate = providerInstance(providerClass);
        if (candidate == null) {
            throw new IllegalStateException("AntiCheat API is not initialised yet");
        }
        Class<?> apiClass = Class.forName(API_CLASS, true, anticheatClassLoader);
        if (!apiClass.isInstance(candidate)) {
            return false;
        }
        Class<?> definitionClass = Class.forName(DEFINITION_CLASS, true, anticheatClassLoader);
        Method registerMethod = apiClass.getMethod("register", definitionClass);
        Method unregister = apiClass.getMethod("unregister", String.class);
        Method flag = apiClass.getMethod("flag", UUID.class, String.class, String.class);
        Constructor<?> constructor = definitionClass.getConstructor(String.class, String.class, String.class,
                String.class, String.class, double.class, double.class, boolean.class);

        Object definition = constructor.newInstance(check.id(), check.name(), check.description(),
                check.configName(), "", 25.0, 0.05, false);
        try {
            registerMethod.invoke(candidate, definition);
        } catch (ReflectiveOperationException | RuntimeException error) {
            try {
                unregister.invoke(candidate, check.id());
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Best-effort cleanup; the activation itself is failing.
            }
            throw error;
        }

        this.api = candidate;
        this.flagMethod = flag;
        this.unregisterMethod = unregister;
        this.registered.clear();
        this.registered.add(check.id());
        return true;
    }

    private static Object providerInstance(Class<?> providerClass) throws ReflectiveOperationException {
        Method method;
        try {
            method = providerClass.getMethod("getAPI");
        } catch (NoSuchMethodException missingAlias) {
            method = providerClass.getMethod("get");
        }
        return method.invoke(null);
    }

    boolean isActive() {
        return api != null;
    }

    Set<String> registered() {
        return Set.copyOf(registered);
    }

    boolean flag(UUID playerId, String checkId, String verbose) {
        if (api == null || !registered.contains(checkId)) {
            return false;
        }
        String payload = verbose.length() > MAX_VERBOSE ? verbose.substring(0, MAX_VERBOSE) : verbose;
        try {
            return Boolean.TRUE.equals(flagMethod.invoke(api, playerId, checkId, payload));
        } catch (InvocationTargetException error) {
            reportFailure(checkId, "the anticheat rejected the flag", error.getCause());
            return false;
        } catch (ReflectiveOperationException | RuntimeException error) {
            reportFailure(checkId, "anticheat flag invocation failed", error);
            return false;
        }
    }

    void deactivate() {
        if (api == null) {
            return;
        }
        for (String id : registered) {
            try {
                unregisterMethod.invoke(api, id);
            } catch (ReflectiveOperationException | RuntimeException error) {
                logger.log(Level.FINE, "Unable to unregister external check " + id, error);
            }
        }
        registered.clear();
        reportedFailures.clear();
        api = null;
        flagMethod = null;
        unregisterMethod = null;
    }

    private void reportFailure(String checkId, String message, Throwable error) {
        if (!reportedFailures.add(checkId)) {
            logger.log(Level.FINE, message + " for " + checkId, error);
            return;
        }
        logger.log(Level.WARNING, message + " for " + checkId + ": " + error, error);
    }
}