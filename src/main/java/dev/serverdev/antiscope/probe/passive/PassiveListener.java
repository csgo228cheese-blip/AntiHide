package dev.serverdev.antiscope.probe.passive;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.util.KnownPack;
import com.github.retrooper.packetevents.wrapper.configuration.client.WrapperConfigClientPluginMessage;
import com.github.retrooper.packetevents.wrapper.configuration.client.WrapperConfigClientSelectKnownPacks;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPluginMessage;
import dev.serverdev.antiscope.session.ClientSession;
import dev.serverdev.antiscope.session.SessionRegistry;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Collects the signals every client sends on its own: the brand, the channels it registers and the
 * known-pack list of the configuration phase. Nothing is sent to the client here.
 */
public final class PassiveListener implements PacketListener {

    private static final String BRAND_CHANNEL = "minecraft:brand";
    private static final String REGISTER_CHANNEL = "minecraft:register";
    private static final String UNREGISTER_CHANNEL = "minecraft:unregister";

    private final SessionRegistry sessions;
    private final boolean collectBrand;
    private final boolean collectKnownPacks;
    private final boolean collectModChannels;
    private final Consumer<UUID> brandObserver;

    public PassiveListener(SessionRegistry sessions, boolean collectBrand, boolean collectKnownPacks,
                           boolean collectModChannels, Consumer<UUID> brandObserver) {
        this.sessions = sessions;
        this.collectBrand = collectBrand;
        this.collectKnownPacks = collectKnownPacks;
        this.collectModChannels = collectModChannels;
        this.brandObserver = brandObserver;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        UUID uuid = event.getUser() == null ? null : event.getUser().getUUID();
        if (uuid == null) {
            return;
        }
        ClientSession session = sessions.getOrCreate(uuid,
                event.getUser().getProfile() == null ? "?" : event.getUser().getProfile().getName(), 0);
        if (event.getPacketType() == PacketType.Play.Client.PLUGIN_MESSAGE) {
            WrapperPlayClientPluginMessage message = new WrapperPlayClientPluginMessage(event);
            handlePluginMessage(session, message.getChannelName(), message.getData());
        } else if (event.getPacketType() == PacketType.Configuration.Client.PLUGIN_MESSAGE) {
            WrapperConfigClientPluginMessage message = new WrapperConfigClientPluginMessage(event);
            handlePluginMessage(session, message.getChannelName(), message.getData());
        } else if (collectKnownPacks
                && event.getPacketType() == PacketType.Configuration.Client.SELECT_KNOWN_PACKS) {
            WrapperConfigClientSelectKnownPacks packet = new WrapperConfigClientSelectKnownPacks(event);
            handleKnownPacks(session, packet.getKnownPacks());
        }
    }

    private void handlePluginMessage(ClientSession session, String channel, byte[] data) {
        if (channel == null || data == null) {
            return;
        }
        switch (channel) {
            case BRAND_CHANNEL -> {
                if (collectBrand) {
                    session.setBrand(new String(data, StandardCharsets.UTF_8));
                    if (brandObserver != null) {
                        brandObserver.accept(session.uuid());
                    }
                }
            }
            case REGISTER_CHANNEL -> session.addChannels(ChannelPayload.parseRegister(data));
            case UNREGISTER_CHANNEL -> session.removeChannels(ChannelPayload.parseRegister(data));
            default -> {
                if (collectModChannels) {
                    ModChannels.Detection detection = ModChannels.analyze(channel, data);
                    if (detection != null) {
                        session.recordPassiveMod(detection.mod(), detection.directionViolation());
                    }
                }
            }
        }
    }

    private static void handleKnownPacks(ClientSession session, List<KnownPack> packs) {
        if (packs == null) {
            return;
        }
        List<KnownPacks.Pack> parsed = new ArrayList<>(packs.size());
        for (KnownPack pack : packs) {
            parsed.add(new KnownPacks.Pack(pack.getNamespace(), pack.getId(), pack.getVersion()));
        }
        session.setKnownPacks(KnownPacks.of(parsed));
    }
}