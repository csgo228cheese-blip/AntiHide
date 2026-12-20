package dev.serverdev.antiscope.probe.anvil;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientNameItem;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.SignalKind;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Secondary probe for clients whose sign probe is blocked: opens a virtual anvil whose input item
 * carries a translatable custom name, and reads the resolved name from the {@code Name Item}
 * packet the client sends when the screen closes.
 *
 * <p>Unlike the sign probe the anvil screen is visible for a moment, which is why it is disabled
 * by default and only used when the sign probe produced no reply.</p>
 */
public final class AnvilProbeService implements PacketListener {

    private final Plugin plugin;
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    private record Pending(ProbeKey key, String fallback, BiConsumer<Player, SignalKind> handler) {
    }

    public AnvilProbeService(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Opens the anvil for one key. Returns false when a probe for this player is already pending.
     * The reply (or {@link SignalKind#NO_REPLY} after the timeout) is delivered on the main thread.
     */
    public boolean probe(Player player, ProbeKey key, int timeoutTicks,
                         BiConsumer<Player, SignalKind> handler) {
        String fallback = "ah" + Long.toString(random.nextLong() & Long.MAX_VALUE, 36);
        Pending fresh = new Pending(key, fallback, handler);
        if (pending.putIfAbsent(player.getUniqueId(), fresh) != null) {
            return false;
        }
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.translatable(key.id()).fallback(fallback));
        item.setItemMeta(meta);

        Inventory inventory = Bukkit.createInventory(null, InventoryType.ANVIL, Component.text(" "));
        inventory.setItem(0, item);
        player.openInventory(inventory);

        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (pending.containsKey(player.getUniqueId()) && player.isOnline()) {
                player.closeInventory();
            }
        }, 1L);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Pending timedOut = pending.remove(player.getUniqueId());
            if (timedOut != null) {
                if (player.isOnline()) {
                    player.closeInventory();
                }
                timedOut.handler().accept(player, SignalKind.NO_REPLY);
            }
        }, Math.max(2L, timeoutTicks));
        return true;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.NAME_ITEM) {
            return;
        }
        UUID uuid = event.getUser() == null ? null : event.getUser().getUUID();
        if (uuid == null) {
            return;
        }
        Pending current = pending.remove(uuid);
        if (current == null) {
            return;
        }
        WrapperPlayClientNameItem packet = new WrapperPlayClientNameItem(event);
        SignalKind kind = AnvilNameEvaluator.classify(current.key(), packet.getItemName(), current.fallback());
        event.setCancelled(true);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null) {
                player.closeInventory();
                current.handler().accept(player, kind);
            }
        });
    }

    public void clear(Player player) {
        UUID uuid = player.getUniqueId();
        pending.remove(uuid);
        if (player.isOnline()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> player.closeInventory());
        }
    }
}