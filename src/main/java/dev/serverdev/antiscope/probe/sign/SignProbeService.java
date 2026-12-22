package dev.serverdev.antiscope.probe.sign;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import dev.serverdev.antiscope.config.WrapMode;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ProbeKey;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends the MC-265322 sign probe: a phantom oak sign a few blocks below the player, the probe
 * components as its front text, an open-sign-editor packet and an immediate close-window packet.
 * Nothing is written to the world; the real block state is restored one tick later.
 *
 * <p>A timed-out batch can be resent with the same nonce, fallbacks and position, so a slow client
 * that answers late still matches the batch instead of producing an unmatched reply.</p>
 */
public final class SignProbeService {

    private static final String NONCE_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int NONCE_LENGTH = 8;
    private static final int FALLBACK_LENGTH = 6;

    private final Plugin plugin;
    private final java.util.function.Consumer<String> debugLog;
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, InFlight> pending = new ConcurrentHashMap<>();
    private final Map<UUID, SignBatch> expired = new ConcurrentHashMap<>();

    public SignProbeService(Plugin plugin) {
        this(plugin, message -> { });
    }

    public SignProbeService(Plugin plugin, java.util.function.Consumer<String> debugLog) {
        this.plugin = plugin;
        this.debugLog = debugLog;
    }

    private static final class InFlight {
        final SignBatch batch;
        final Location location;
        final BlockData original;
        final long revertAtTick;
        volatile boolean answered;

        InFlight(SignBatch batch, Location location, BlockData original, long revertAtTick) {
            this.batch = batch;
            this.location = location;
            this.original = original;
            this.revertAtTick = revertAtTick;
        }
    }

    /**
     * Sends one batch on the player's current thread. Returns the batch that is now waiting for an
     * {@code Update Sign}; a previous batch of the same player is expired first.
     */
    public SignBatch probe(Player player, List<ProbeKey> keys, WrapMode wrap, int yOffset, long nowTick,
                           int timeoutTicks) {
        if (keys.isEmpty() || keys.size() > 3) {
            throw new IllegalArgumentException("a sign batch carries 1..3 keys, got " + keys.size());
        }
        User user = user(player);
        if (user == null) {
            return null;
        }
        expire(player.getUniqueId());
        World world = player.getWorld();
        Location feet = player.getLocation();
        int bx = feet.getBlockX();
        int bz = feet.getBlockZ();
        int y = ProbePosition.chooseY(feet.getBlockY(), world.getMinHeight(), world.getMaxHeight(),
                yOffset, candidate -> isFree(world, bx, candidate, bz));
        Location location = new Location(world, bx, y, bz);
        Block block = location.getBlock();
        if (block.getState() instanceof TileState) {
            // ProbePosition avoids tile entities; if the column had none free we skip this player.
            return null;
        }
        BlockData original = block.getBlockData();

        String nonce = randomString(NONCE_LENGTH);
        List<String> fallbacks = new ArrayList<>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            fallbacks.add(randomString(FALLBACK_LENGTH));
        }
        SignBatch batch = new SignBatch(new Vector3i(bx, y, bz), keys, nonce, fallbacks, nowTick + timeoutTicks);
        sendPackets(user, batch, wrap);
        pending.put(player.getUniqueId(), new InFlight(batch, location, original, nowTick + 1));
        debugLog.accept("sign probe sent to " + player.getName() + " at " + batch.pos() + " keys=" + keys
                + " nonce=" + nonce + " fallbacks=" + fallbacks);
        return batch;
    }

    /**
     * Re-sends the batch that just timed out with the same position, nonce, fallbacks and keys,
     * but a fresh deadline. The client may answer either copy; both carry the same nonce.
     */
    public SignBatch resendLast(Player player, WrapMode wrap, int yOffset, long nowTick,
                                int timeoutTicks) {
        SignBatch batch = expired.remove(player.getUniqueId());
        if (batch == null) {
            return null;
        }
        User user = user(player);
        if (user == null) {
            return null;
        }
        World world = player.getWorld();
        Vector3i pos = batch.pos();
        Location location = new Location(world, pos.getX(), pos.getY(), pos.getZ());
        Block block = location.getBlock();
        if (block.getState() instanceof TileState) {
            return null;
        }
        BlockData original = block.getBlockData();
        SignBatch updated = batch.withDeadline(nowTick + timeoutTicks);
        sendPackets(user, updated, wrap);
        pending.put(player.getUniqueId(), new InFlight(updated, location, original, nowTick + 1));
        debugLog.accept("sign probe resent to " + player.getName() + " at " + updated.pos() + " keys="
                + updated.keys() + " nonce=" + updated.nonce() + " fallbacks=" + updated.fallbacks());
        return updated;
    }

    private static void sendPackets(User user, SignBatch batch, WrapMode wrap) {
        List<Component> lines = new ArrayList<>(SignNbt.LINES);
        for (int i = 0; i < batch.keys().size(); i++) {
            ProbeKey key = batch.keys().get(i);
            String fallback = i < batch.fallbacks().size() ? batch.fallbacks().get(i) : "";
            if (key.type() == KeyType.KEYBIND) {
                lines.add(SignNbt.keybind(key.id()));
            } else {
                lines.add(SignNbt.wrapped(key.id(), fallback, wrap));
            }
        }
        lines.add(Component.text(batch.nonce()));

        Vector3i pos = batch.pos();
        ClientVersion version = user.getClientVersion();
        NBTCompound nbt = SignNbt.build(lines, version);
        WrappedBlockState signState = StateTypes.OAK_SIGN.createBlockState(version);

        user.sendPacket(new WrapperPlayServerBlockChange(pos, signState));
        user.sendPacket(new WrapperPlayServerBlockEntityData(pos, BlockEntityTypes.SIGN, nbt));
        user.sendPacket(new WrapperPlayServerOpenSignEditor(pos, true));
        user.sendPacket(new WrapperPlayServerCloseWindow(0));
    }

    /** Called from the packet listener (Netty thread). Returns the matching batch, if any. */
    public SignBatch acceptReply(UUID uuid, Vector3i pos, String[] lines) {
        InFlight inFlight = pending.get(uuid);
        if (inFlight == null || inFlight.answered) {
            return null;
        }
        if (!inFlight.batch.matches(pos, lines)) {
            debugLog.accept("unmatched UpdateSign pos=" + pos + " lines=" + java.util.Arrays.toString(lines)
                    + " expected=" + inFlight.batch);
            return null;
        }
        inFlight.answered = true;
        return inFlight.batch;
    }

    /**
     * Restores the block of an answered or timed-out probe. Must run on the main thread. Returns
     * the batch when it timed out unanswered.
     */
    public SignBatch tick(Player player, long nowTick) {
        InFlight inFlight = pending.get(player.getUniqueId());
        if (inFlight == null) {
            return null;
        }
        boolean timedOut = nowTick > inFlight.batch.deadlineTick();
        if (!inFlight.answered && !timedOut) {
            return null;
        }
        if (nowTick < inFlight.revertAtTick) {
            return null;
        }
        pending.remove(player.getUniqueId(), inFlight);
        restore(player, inFlight.location, inFlight.original);
        if (!inFlight.answered) {
            expired.put(player.getUniqueId(), inFlight.batch);
        }
        return inFlight.answered ? null : inFlight.batch;
    }

    /** Restores every pending block of a player (quit, disable, forced cancel). */
    public void clear(Player player) {
        expired.remove(player.getUniqueId());
        InFlight inFlight = pending.remove(player.getUniqueId());
        if (inFlight != null && player.isOnline()) {
            restore(player, inFlight.location, inFlight.original);
        }
    }

    /** Restores the block of an answered probe right away (called from the reply handler). */
    public void finish(Player player) {
        expired.remove(player.getUniqueId());
        InFlight inFlight = pending.remove(player.getUniqueId());
        if (inFlight != null && player.isOnline()) {
            restore(player, inFlight.location, inFlight.original);
        }
    }

    public boolean isPending(UUID uuid) {
        return pending.containsKey(uuid);
    }

    private void expire(UUID uuid) {
        expired.remove(uuid);
        InFlight inFlight = pending.remove(uuid);
        if (inFlight == null) {
            return;
        }
        Player player = plugin.getServer().getPlayer(uuid);
        if (player != null && player.isOnline()) {
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> restore(player, inFlight.location, inFlight.original));
        }
    }

    private static void restore(Player player, Location location, BlockData original) {
        if (player.isOnline()) {
            player.sendBlockChange(location, original);
        }
    }

    private static boolean isFree(World world, int x, int y, int z) {
        Block block = world.getBlockAt(x, y, z);
        return block.getType().isAir() && !(block.getState() instanceof TileState);
    }

    private static User user(Player player) {
        try {
            return PacketEvents.getAPI().getPlayerManager().getUser(player);
        } catch (Throwable error) {
            return null;
        }
    }

    private String randomString(int length) {
        StringBuilder builder = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            builder.append(NONCE_ALPHABET.charAt(random.nextInt(NONCE_ALPHABET.length())));
        }
        return builder.toString();
    }
}
