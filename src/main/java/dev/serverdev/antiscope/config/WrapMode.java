package dev.serverdev.antiscope.config;

/**
 * How a probe key is wrapped before it is written to a sign line.
 *
 * <p>{@link #PLAIN} sends the bare translatable component. {@link #PERCENT_S} wraps it in
 * {@code translate("%s", <probe>)}; translation filters that only inspect the top-level key of a
 * component miss the nested one. {@link #WITH} nests the probe as a {@code with} argument, which
 * hides it one level deeper again.</p>
 */
public enum WrapMode {
    PLAIN,
    PERCENT_S,
    WITH
}