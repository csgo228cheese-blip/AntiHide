package dev.serverdev.antiscope.probe.sign;

import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.serverdev.antiscope.config.WrapMode;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignNbtTest {

    @Test
    void structuredFor1215AndNewer() {
        NBTCompound root = SignNbt.build(
                List.of(SignNbt.plain("key.meteor-client.open-gui", "abc123")),
                ClientVersion.V_1_21_5);

        NBTCompound front = root.getCompoundTagOrThrow("front_text");
        NBTList<NBTCompound> messages = front.getCompoundListTagOrThrow("messages");
        assertEquals(4, messages.size());
        assertEquals("key.meteor-client.open-gui", messages.getTag(0).getStringTagValueOrThrow("translate"));
        assertEquals("abc123", messages.getTag(0).getStringTagValueOrThrow("fallback"));
        assertEquals("", messages.getTag(1).getStringTagValueOrThrow("text"));
        assertFalse(root.getBoolean("is_waxed"));
        assertEquals(4, root.getCompoundTagOrThrow("back_text").getCompoundListTagOrThrow("messages").size());
    }

    @Test
    void structuredFor264() {
        NBTCompound root = SignNbt.build(List.of(SignNbt.plain("key.freecam.toggle", "zz")), ClientVersion.V_26_4);

        NBTCompound first = root.getCompoundTagOrThrow("front_text")
                .getCompoundListTagOrThrow("messages").getTag(0);
        assertEquals("key.freecam.toggle", first.getStringTagValueOrThrow("translate"));
    }

    @Test
    void jsonStringsFor1214() {
        NBTCompound root = SignNbt.build(
                List.of(SignNbt.plain("key.meteor-client.open-gui", "abc123")),
                ClientVersion.V_1_21_4);

        NBTList<NBTString> messages = root.getCompoundTagOrThrow("front_text")
                .getStringListTagOrThrow("messages");
        assertEquals(4, messages.size());
        JsonObject json = JsonParser.parseString(messages.getTag(0).getValue()).getAsJsonObject();
        assertEquals("key.meteor-client.open-gui", json.get("translate").getAsString());
        assertEquals("abc123", json.get("fallback").getAsString());
        assertEquals("", JsonParser.parseString(messages.getTag(1).getValue())
                .getAsJsonObject().get("text").getAsString());
    }

    @Test
    void keybindEncodingInBothFormats() {
        NBTCompound structured = SignNbt.build(List.of(SignNbt.keybind("key.forward")), ClientVersion.V_1_21_5);
        assertEquals("key.forward", structured.getCompoundTagOrThrow("front_text")
                .getCompoundListTagOrThrow("messages").getTag(0).getStringTagValueOrThrow("keybind"));

        NBTCompound legacy = SignNbt.build(List.of(SignNbt.keybind("key.forward")), ClientVersion.V_1_21_4);
        JsonObject json = JsonParser.parseString(legacy.getCompoundTagOrThrow("front_text")
                .getStringListTagOrThrow("messages").getTag(0).getValue()).getAsJsonObject();
        assertEquals("key.forward", json.get("keybind").getAsString());
    }

    @Test
    void percentSWrapNestsTheProbe() {
        Component wrapped = SignNbt.wrapped("key.meteor-client.open-gui", "fb", WrapMode.PERCENT_S);
        NBTCompound root = SignNbt.build(List.of(wrapped), ClientVersion.V_1_21_5);

        NBTCompound outer = root.getCompoundTagOrThrow("front_text")
                .getCompoundListTagOrThrow("messages").getTag(0);
        assertEquals("%s", outer.getStringTagValueOrThrow("translate"));
        assertTrue(outer.getTagOrNull("fallback") == null);
        NBTList<NBTCompound> with = outer.getCompoundListTagOrThrow("with");
        assertEquals(1, with.size());
        assertEquals("key.meteor-client.open-gui", with.getTag(0).getStringTagValueOrThrow("translate"));
        assertEquals("fb", with.getTag(0).getStringTagValueOrThrow("fallback"));
    }

    @Test
    void withWrapNestsTwice() {
        Component wrapped = SignNbt.wrapped("key.meteor-client.open-gui", "fb", WrapMode.WITH);
        NBTCompound root = SignNbt.build(List.of(wrapped), ClientVersion.V_1_21_11);

        NBTCompound outer = root.getCompoundTagOrThrow("front_text")
                .getCompoundListTagOrThrow("messages").getTag(0);
        NBTCompound middle = outer.getCompoundListTagOrThrow("with").getTag(0);
        NBTCompound inner = middle.getCompoundListTagOrThrow("with").getTag(0);
        assertEquals("key.meteor-client.open-gui", inner.getStringTagValueOrThrow("translate"));
        assertEquals("fb", inner.getStringTagValueOrThrow("fallback"));
    }

    @Test
    void plainWrapHasNoWithList() {
        NBTCompound root = SignNbt.build(
                List.of(SignNbt.wrapped("key.wurst.zoom", "fb", WrapMode.PLAIN)),
                ClientVersion.V_1_21_5);

        NBTCompound first = root.getCompoundTagOrThrow("front_text")
                .getCompoundListTagOrThrow("messages").getTag(0);
        assertTrue(first.getTagOrNull("with") == null);
        assertEquals("key.wurst.zoom", first.getStringTagValueOrThrow("translate"));
    }

    @Test
    void unknownVersionFallsBackWithoutThrowing() {
        assertTrue(SignNbt.isStructured(ClientVersion.getById(Integer.MAX_VALUE)));
        NBTCompound root = SignNbt.build(List.of(SignNbt.plain("a", "b")),
                ClientVersion.getById(Integer.MAX_VALUE));
        assertEquals(4, root.getCompoundTagOrThrow("front_text")
                .getCompoundListTagOrThrow("messages").size());
    }
}