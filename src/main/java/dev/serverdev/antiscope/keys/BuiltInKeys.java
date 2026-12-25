package dev.serverdev.antiscope.keys;

import java.util.List;

/**
 * Probe keys compiled into the plugin. Every key was read from the mod's own language file (or its
 * keybinding registration) on the 1.21.11 branch; the {@code mod} field is the Fabric mod id where
 * it is known. Users can override or disable any entry in {@code keys.yml}.
 */
public final class BuiltInKeys {

    private BuiltInKeys() {
    }

    public static List<ProbeKey> all() {
        return List.of(
                // ---- cheat clients and their addons ----
                key("key.meteor-client.open-gui", "meteor-client", "Meteor Client", KeyType.KEYBIND,
                        ModCategory.HACK, Confidence.HIGH),
                key("key.category.meteor-client.meteor-client", "meteor-client", "Meteor Client", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.HIGH),
                key("key.meteor-client.open-commands", "meteor-client", "Meteor Client", KeyType.KEYBIND,
                        ModCategory.HACK, Confidence.MEDIUM),
                key("item.meteorplus.logo", "meteor-plus", "Meteor+ (Meteor addon)", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.HIGH),
                key("modmenu.descriptionTranslation.meteorist", "meteorist", "Meteorist (Meteor addon)",
                        KeyType.TRANSLATE, ModCategory.HACK, Confidence.HIGH),
                key("liquidbounce.module.killaura.name", "liquidbounce", "LiquidBounce", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.HIGH),
                key("liquidbounce.module.autoarmor.name", "liquidbounce", "LiquidBounce", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.MEDIUM),
                key("bleachhack.module.killaura", "bleachhack", "BleachHack", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.HIGH),
                key("descriptions.combat.aura", "thunderhack", "ThunderHack", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.HIGH),
                key("descriptions.combat.autocrystal", "thunderhack", "ThunderHack", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.MEDIUM),
                key("emc.module.killaura.name", "aristois", "Aristois", KeyType.TRANSLATE,
                        ModCategory.HACK, Confidence.HIGH),

                // ---- disallowed utilities ----
                key("key.freecam.toggle", "freecam", "Freecam", KeyType.KEYBIND,
                        ModCategory.DISALLOWED, Confidence.HIGH),
                key("settings.antiXrayMode", "seedcrackerx", "SeedcrackerX", KeyType.TRANSLATE,
                        ModCategory.DISALLOWED, Confidence.MEDIUM),
                key("cracker.already", "seedcrackerx", "SeedcrackerX", KeyType.TRANSLATE,
                        ModCategory.DISALLOWED, Confidence.MEDIUM),
                key("xray.mod_name", "advanced-xray", "Advanced XRay", KeyType.TRANSLATE,
                        ModCategory.DISALLOWED, Confidence.MEDIUM),
                key("key.xtoxray.toggle", "x-to-xray", "X to Xray", KeyType.KEYBIND,
                        ModCategory.DISALLOWED, Confidence.MEDIUM),
                key("baritone.setting.allowBreak", "baritone", "Baritone", KeyType.TRANSLATE,
                        ModCategory.DISALLOWED, Confidence.MEDIUM),
                key("key.baritone.toggle", "baritone", "Baritone", KeyType.KEYBIND,
                        ModCategory.DISALLOWED, Confidence.MEDIUM),
                key("litematica.hotkey.name.openmainmenuscreen", "litematica", "Litematica", KeyType.KEYBIND,
                        ModCategory.DISALLOWED, Confidence.LOW),

                // ---- known utilities and canaries ----
                key("key.wurst.zoom", "wurst", "Wurst Client", KeyType.KEYBIND,
                        ModCategory.HACK, Confidence.MEDIUM),
                key("key.push_to_talk", "voicechat", "Simple Voice Chat", KeyType.KEYBIND,
                        ModCategory.UTILITY, Confidence.HIGH),
                key("key.emotecraft.fastchoose", "emotecraft", "Emotecraft", KeyType.KEYBIND,
                        ModCategory.UTILITY, Confidence.HIGH),
                key("key.emotecraft.stop", "emotecraft", "Emotecraft", KeyType.KEYBIND,
                        ModCategory.UTILITY, Confidence.MEDIUM),
                key("key.category.emotecraft.keybinding", "emotecraft", "Emotecraft", KeyType.TRANSLATE,
                        ModCategory.UTILITY, Confidence.HIGH),
                key("sodium.option_impact.low", "sodium", "Sodium", KeyType.TRANSLATE,
                        ModCategory.UTILITY, Confidence.HIGH),
                key("of.key.zoom", "optifine", "OptiFine", KeyType.KEYBIND,
                        ModCategory.UTILITY, Confidence.MEDIUM),
                key("gui.xaero_minimap", "xaero-minimap", "Xaero's Minimap", KeyType.TRANSLATE,
                        ModCategory.UTILITY, Confidence.MEDIUM),
                key("tweakeroo.gui.button.config_gui.tweaks", "tweakeroo", "Tweakeroo", KeyType.TRANSLATE,
                        ModCategory.UTILITY, Confidence.LOW));
    }

    private static ProbeKey key(String id, String mod, String label, KeyType type, ModCategory category,
                                Confidence confidence) {
        return new ProbeKey(id, mod, label, type, category, confidence, true);
    }
}