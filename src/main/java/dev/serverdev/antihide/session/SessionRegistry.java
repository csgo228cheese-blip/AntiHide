package dev.serverdev.antihide.session;

import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SessionRegistry {

    private final Map<UUID, ClientSession> sessions = new ConcurrentHashMap<>();

    public ClientSession create(UUID uuid, String name, long joinedAtTick) {
        ClientSession session = new ClientSession(uuid, name, joinedAtTick);
        sessions.put(uuid, session);
        return session;
    }

    public ClientSession getOrCreate(Player player, long joinedAtTick) {
        return sessions.computeIfAbsent(player.getUniqueId(),
                uuid -> new ClientSession(uuid, player.getName(), joinedAtTick));
    }

    public ClientSession get(UUID uuid) {
        return sessions.get(uuid);
    }

    public ClientSession remove(UUID uuid) {
        return sessions.remove(uuid);
    }

    public Collection<ClientSession> all() {
        return List.copyOf(sessions.values());
    }

    public int size() {
        return sessions.size();
    }

    public void clear() {
        sessions.clear();
    }
}