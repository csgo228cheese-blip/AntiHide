package dev.serverdev.antiscope.stats;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Persistent statistics of one account. The store keeps one JSON file per
 * account; fields are public for Gson and mutated only under the profile lock.
 */
public final class PlayerProfile {
    public String uuid = "";
    public String name = "";
    public List<String> names = new ArrayList<>();
    public long firstSeen;
    public long lastSeen;
    public int joins;

    /** Cache-fingerprint device ids this account has used. */
    public Map<String, LinkStat> devices = new LinkedHashMap<>();
    /** IP addresses this account has joined from. */
    public Map<String, LinkStat> ips = new LinkedHashMap<>();
    /** Mods resolved by probes, with use counts. */
    public Map<String, ModStat> mods = new LinkedHashMap<>();
    /** Detections/evidence observed for this account. */
    public Map<String, DetectionStat> detections = new LinkedHashMap<>();
    /** Client brands seen for this account. */
    public Map<String, BrandStat> brands = new LinkedHashMap<>();
    public Set<String> channels = new LinkedHashSet<>();
    public Set<String> knownPacks = new LinkedHashSet<>();

    public String lastClass = "PENDING";
    public int lastScore;
    public long lastClassified;
    public List<String> lastMods = new ArrayList<>();
    public List<String> lastEvidence = new ArrayList<>();
    public Map<String, String> lastObservations = new LinkedHashMap<>();
    /** Recent sessions, newest last, capped by the store. */
    public List<SessionStat> sessions = new ArrayList<>();

    public static final class LinkStat {
        public long firstSeen;
        public long lastSeen;
        public int count;
    }

    public static final class ModStat {
        public long firstSeen;
        public long lastSeen;
        public int count;
        public String lastClass = "";
    }

    public static final class DetectionStat {
        public long firstSeen;
        public long lastSeen;
        public int count;
        public String detail = "";
    }

    public static final class BrandStat {
        public long firstSeen;
        public long lastSeen;
        public int count;
    }

    public static final class SessionStat {
        public long join;
        public long quit;
        public String ip = "";
        public String brand = "";
        public String clientClass = "PENDING";
        public int score;
        public List<String> mods = new ArrayList<>();
        public List<String> detections = new ArrayList<>();
    }
}
