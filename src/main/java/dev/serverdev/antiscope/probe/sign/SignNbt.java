package dev.serverdev.antiscope.probe.sign;

import com.github.retrooper.packetevents.protocol.nbt.NBTByte;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import dev.serverdev.antiscope.config.WrapMode;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.KeybindComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.List;

/**
 * Builds the {@code Block Entity Data} payload for the phantom sign.
 *
 * <p>Protocol 1.21.5 replaced the JSON-string sign lines with structured chat components, so the
 * same probe has to be encoded twice: {@code {"translate":...,"fallback":...}} compounds on
 * 1.21.5+ and a Gson-serialised JSON string on 1.20–1.21.4. PacketEvents does not translate one
 * into the other, the protocol version of the receiving client selects the branch.</p>
 */
public final class SignNbt {

    public static final int LINES = 4;

    private SignNbt() {
    }

    public static NBTCompound build(List<Component> lines, ClientVersion version) {
        boolean structured = isStructured(version);
        NBTCompound root = new NBTCompound();
        root.setTag("front_text", side(lines, structured));
        root.setTag("back_text", side(List.of(), structured));
        root.setTag("is_waxed", new NBTByte((byte) 0));
        return root;
    }

    public static boolean isStructured(ClientVersion version) {
        return version == null || version.isNewerThanOrEquals(ClientVersion.V_1_21_5);
    }

    /** A translatable probe with a random fallback: a client without the key echoes the fallback. */
    public static Component plain(String key, String fallback) {
        return Component.translatable(key).fallback(fallback);
    }

    public static Component keybind(String key) {
        return Component.keybind(key);
    }

    /**
     * Wraps a probe so that translation filters which only inspect the top-level key miss it.
     *
     * <p>The random fallback must sit on the innermost component only. A fallback on the outer
     * {@code %s} component replaces the format pattern itself, so the nested probe is never
     * resolved and every client would look like it answered the fallback.</p>
     */
    public static Component wrapped(String key, String fallback, WrapMode mode) {
        Component inner = plain(key, fallback);
        return switch (mode) {
            case PLAIN -> inner;
            case PERCENT_S -> Component.translatable("%s", inner);
            case WITH -> Component.translatable("%s", Component.translatable("%s", inner));
        };
    }

    private static NBTCompound side(List<Component> lines, boolean structured) {
        NBTCompound side = new NBTCompound();
        side.setTag("messages", messages(lines, structured));
        side.setTag("color", new NBTString("black"));
        side.setTag("has_glowing_text", new NBTByte((byte) 0));
        return side;
    }

    private static NBTList<?> messages(List<Component> lines, boolean structured) {
        if (structured) {
            NBTList<NBTCompound> list = NBTList.createCompoundList();
            for (int i = 0; i < LINES; i++) {
                list.addTag(i < lines.size() ? encode(lines.get(i)) : text(""));
            }
            return list;
        }
        NBTList<NBTString> list = NBTList.createStringList();
        for (int i = 0; i < LINES; i++) {
            list.addTag(new NBTString(i < lines.size()
                    ? GsonComponentSerializer.gson().serialize(lines.get(i))
                    : "{\"text\":\"\"}"));
        }
        return list;
    }

    private static NBTCompound encode(Component component) {
        if (component instanceof TranslatableComponent translatable) {
            NBTCompound tag = new NBTCompound();
            tag.setTag("translate", new NBTString(translatable.key()));
            if (translatable.fallback() != null && !translatable.fallback().isEmpty()) {
                tag.setTag("fallback", new NBTString(translatable.fallback()));
            }
            if (!translatable.arguments().isEmpty()) {
                NBTList<NBTCompound> with = NBTList.createCompoundList();
                for (net.kyori.adventure.text.TranslationArgument argument : translatable.arguments()) {
                    Object value = argument.value();
                    Component arg = value instanceof Component nested ? nested : Component.text(String.valueOf(value));
                    with.addTag(encode(arg));
                }
                tag.setTag("with", with);
            }
            return tag;
        }
        if (component instanceof KeybindComponent keybind) {
            NBTCompound tag = new NBTCompound();
            tag.setTag("keybind", new NBTString(keybind.keybind()));
            return tag;
        }
        return text(PlainTextComponentSerializer.plainText().serialize(component));
    }

    private static NBTCompound text(String value) {
        NBTCompound tag = new NBTCompound();
        tag.setTag("text", new NBTString(value));
        return tag;
    }
}