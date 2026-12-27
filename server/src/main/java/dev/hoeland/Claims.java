package dev.hoeland;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Main-thread only. Each claim has its own file, so a change never rewrites its neighbours. */
final class Claims {
    static final class Member {
        final UUID id;
        final String name;
        private final EnumSet<Right> rights;
        Member(UUID id, String name) { this(id, name, EnumSet.noneOf(Right.class)); }
        private Member(UUID id, String name, EnumSet<Right> rights) {
            this.id = id;
            this.name = name;
            this.rights = rights;
        }
        boolean has(Right r) { return rights.contains(r); }
        int count() { return rights.size(); }
        Member toggle(Right r) {
            EnumSet<Right> next = rights.clone();
            if (!next.remove(r)) next.add(r);
            return new Member(id, name, next);
        }
    }

    static final class Claim {
        final String id, ownerName, worldName;
        final UUID owner;
        final Box box;
        private Rules rules = Rules.read(null);
        Integer homeX, homeY, homeZ;
        String customName = "";
        Rules rules() { return rules; }
        boolean hasHome() { return homeX != null && homeY != null && homeZ != null; }
        boolean renamed() { return customName != null && !customName.isEmpty(); }
        String label() { return renamed() ? customName : "领地 #" + id; }
        String shown() { return renamed() ? customName + " #" + id : label(); }
        private Map<UUID, Member> members = new LinkedHashMap<>();
        Member member(UUID id) { return members.get(id); }
        Collection<Member> members() { return Collections.unmodifiableCollection(members.values()); }
        boolean locked(UUID id) {
            return rules.lockRightClick && !owner.equals(id) && !members.containsKey(id);
        }
        boolean allows(UUID id, Right r) {
            Member m = members.get(id);
            if (owner.equals(id)) return true;
            if (m != null) return m.has(r);
            // Secondary checks on destinations and containers must also respect the lock.
            if (rules.lockRightClick && (r == Right.STORAGE || r == Right.PLACE || r == Right.BUCKET)) return false;
            return rules.allowsGuest(r);
        }

        Claim(String id, UUID owner, String ownerName, String worldName, Box box) {
            this.id = id;
            this.owner = owner;
            this.ownerName = ownerName;
            this.worldName = worldName;
            this.box = box;
        }
    }

    private final Path directory;
    final Limits limits;
    private final Map<String, Claim> byId = new HashMap<>();
    private final Map<UUID, List<Claim>> byOwner = new HashMap<>();
    private final Map<UUID, Map<Long, List<Claim>>> worlds = new HashMap<>();

    Claims(Path directory) throws IOException {
        this.directory = Files.createDirectories(directory);
        this.limits = new Limits(this.directory);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.yml")) {
            for (Path file : files) {
                try {
                    YamlConfiguration data = new YamlConfiguration();
                    data.load(file.toFile());
                    String id = file.getFileName().toString().replaceFirst("\\.yml$", "");
                    if (!id.matches("[0-9a-f]{8}")) throw new IllegalArgumentException("invalid id");
                    Box b = new Box(UUID.fromString(data.getString("world")),
                            coord(data,"x0"), coord(data,"y0"), coord(data,"z0"),
                            coord(data,"x1"), coord(data,"y1"), coord(data,"z1"));
                    if (!b.fits(512) || conflict(b) != null) throw new IllegalArgumentException("invalid bounds or overlap");
                    Claim claim = new Claim(id, UUID.fromString(data.getString("owner")),
                            Objects.requireNonNull(data.getString("owner-name")),
                            Objects.requireNonNull(data.getString("world-name")), b);
                    claim.rules = Rules.read(data);
                    if (data.isInt("home-x") && data.isInt("home-y") && data.isInt("home-z")) {
                        int hx = data.getInt("home-x"), hy = data.getInt("home-y"), hz = data.getInt("home-z");
                        if (b.contains(hx, hy, hz)) {
                            claim.homeX = hx;
                            claim.homeY = hy;
                            claim.homeZ = hz;
                        }
                    }
                    if (data.isString("display-name")) {
                        String parsed = checkedName(data.getString("display-name"));
                        if (parsed != null) claim.customName = parsed;
                    }
                    // Version 1.0 files have no members section.
                    if (data.isConfigurationSection("members")) {
                        for (String key : data.getConfigurationSection("members").getKeys(false)) {
                            UUID uid = UUID.fromString(key);
                            if (uid.equals(claim.owner)) continue;
                            String prefix = "members." + key + ".";
                            EnumSet<Right> rights = EnumSet.noneOf(Right.class);
                            for (String token : data.getStringList(prefix + "rights")) {
                                try { rights.add(Right.valueOf(token)); }
                                catch (IllegalArgumentException unknown) { /* Unsupported flags never grant access. */ }
                            }
                            claim.members.put(uid, new Member(uid, data.getString(prefix + "name", key), rights));
                        }
                    }
                    index(claim);
                } catch (InvalidConfigurationException | RuntimeException ex) {
                    throw new IOException("请检查领地文件 " + file, ex);
                }
            }
        }
    }

    private static int coord(YamlConfiguration data, String key) {
        if (!data.isInt(key)) throw new IllegalArgumentException(key);
        return data.getInt(key);
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    private static void chunks(Box b, Consumer<Long> action) {
        for (int x = b.x0 >> 4; x <= b.x1 >> 4; x++)
            for (int z = b.z0 >> 4; z <= b.z1 >> 4; z++)
                action.accept(key(x,z));
    }

    private void index(Claim c) {
        byId.put(c.id, c);
        byOwner.computeIfAbsent(c.owner, u -> new ArrayList<>()).add(c);
        Map<Long, List<Claim>> world = worlds.computeIfAbsent(c.box.world, u -> new HashMap<>());
        chunks(c.box, k -> world.computeIfAbsent(k, v -> new ArrayList<>()).add(c));
    }

    int count() { return byId.size(); }
    Claim get(String id) { return byId.get(id); }
    List<Claim> owned(UUID owner) { return byOwner.getOrDefault(owner, Collections.emptyList()); }
    List<Claim> all() {
        List<Claim> list = new ArrayList<>(byId.values());
        list.sort(Comparator.comparing(c -> c.id));
        return list;
    }

    Claim at(UUID world, int x, int y, int z) {
        Map<Long, List<Claim>> map = worlds.get(world);
        if (map == null) return null;
        List<Claim> local = map.get(key(x >> 4, z >> 4));
        if (local != null) for (Claim c : local) if (c.box.contains(x, y, z)) return c;
        return null;
    }

    Claim conflict(Box b) {
        Map<Long, List<Claim>> map = worlds.get(b.world);
        if (map == null) return null;
        for (int x = b.x0 >> 4; x <= b.x1 >> 4; x++)
            for (int z = b.z0 >> 4; z <= b.z1 >> 4; z++) {
                List<Claim> local = map.get(key(x, z));
                if (local != null) for (Claim c : local) if (b.overlaps(c.box)) return c;
            }
        return null;
    }

    Claim add(UUID owner, String name, String world, Box b) throws IOException {
        if (!b.fits(512) || conflict(b) != null) throw new IllegalArgumentException("invalid claim");
        String id;
        do { id = UUID.randomUUID().toString().substring(0, 8); } while (byId.containsKey(id));
        Claim c = new Claim(id, owner, name, world, b);
        save(c, c.members, c.rules);
        index(c);
        return c;
    }

    // Compare the exact claim and member shown in the menu before changing anything.
    boolean edit(UUID actor, Claim c, Member previous, Member replacement) throws IOException {
        if (get(c.id) != c || !actor.equals(c.owner) || (previous == null && replacement == null)) return false;
        UUID uid = previous == null ? replacement.id : previous.id;
        if (uid.equals(c.owner) || c.member(uid) != previous ||
                (replacement != null && !uid.equals(replacement.id))) return false;
        Map<UUID, Member> next = new LinkedHashMap<>(c.members);
        if (replacement == null) next.remove(uid);
        else next.put(uid, replacement);
        save(c, next, c.rules);
        c.members = next;
        return true;
    }

    boolean configure(UUID actor, Claim c, Rules previous, Rules replacement) throws IOException {
        if (get(c.id) != c || !actor.equals(c.owner) || c.rules != previous || replacement == null) return false;
        save(c, c.members, replacement);
        c.rules = replacement;
        return true;
    }

    boolean home(UUID actor, Claim c, Integer x, Integer y, Integer z) throws IOException {
        if (get(c.id) != c || !actor.equals(c.owner)) return false;
        if (x != null && (y == null || z == null || !c.box.contains(x, y, z))) return false;
        save(c, c.members, c.rules, x, y, z);
        c.homeX = x;
        c.homeY = y;
        c.homeZ = z;
        return true;
    }

    static String checkedName(String input) {
        if (input == null) return null;
        String name = input.trim();
        if (name.isEmpty() || "取消".equals(name)) return null;
        int points = name.codePointCount(0, name.length());
        if (points < 1 || points > 12) return null;
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            if (cp != ' ' && cp != '_' && cp != '-' && !Character.isLetter(cp) && !Character.isDigit(cp)) return null;
            if (Character.isISOControl(cp)) return null;
            i += Character.charCount(cp);
        }
        return name;
    }

    boolean taken(UUID owner, Claim except, String name) {
        for (Claim other : owned(owner)) {
            if (other != except && other.label().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    boolean rename(UUID actor, Claim c, String next) throws IOException {
        if (c == null || get(c.id) != c || !actor.equals(c.owner)) return false;
        String name = next == null ? "" : next.trim();
        if (!name.isEmpty()) {
            name = checkedName(name);
            if (name == null || taken(actor, c, name)) return false;
        }
        String previous = c.customName;
        c.customName = name;
        try {
            save(c, c.members, c.rules);
        } catch (IOException ex) {
            c.customName = previous;
            throw ex;
        }
        return true;
    }

    private void save(Claim c, Map<UUID, Member> members, Rules rules) throws IOException {
        save(c, members, rules, c.homeX, c.homeY, c.homeZ);
    }

    private void save(Claim c, Map<UUID, Member> members, Rules rules, Integer hx, Integer hy, Integer hz) throws IOException {
        YamlConfiguration data = new YamlConfiguration();
        Box b = c.box;
        data.set("owner", c.owner.toString()); data.set("owner-name", c.ownerName);
        data.set("world", b.world.toString()); data.set("world-name", c.worldName);
        data.set("x0", b.x0); data.set("y0", b.y0); data.set("z0", b.z0);
        data.set("x1", b.x1); data.set("y1", b.y1); data.set("z1", b.z1);
        if (hx != null && hy != null && hz != null) {
            data.set("home-x", hx);
            data.set("home-y", hy);
            data.set("home-z", hz);
        }
        if (c.renamed()) data.set("display-name", c.customName);
        rules.write(data);
        for (Member member : members.values()) {
            String prefix = "members." + member.id + ".";
            data.set(prefix + "name", member.name);
            List<String> flags = new ArrayList<>();
            for (Right right : member.rights) flags.add(right.name());
            data.set(prefix + "rights", flags);
        }
        Path tmp = Files.createTempFile(directory, c.id, ".tmp");
        Path target = directory.resolve(c.id + ".yml");
        try {
            data.save(tmp.toFile());
            try { Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }

    void delete(Claim c) throws IOException {
        Files.delete(directory.resolve(c.id + ".yml"));
        byId.remove(c.id);
        List<Claim> list = byOwner.get(c.owner);
        list.remove(c);
        if (list.isEmpty()) byOwner.remove(c.owner);
        Map<Long, List<Claim>> world = worlds.get(c.box.world);
        chunks(c.box, k -> {
            List<Claim> local = world.get(k);
            local.remove(c);
            if (local.isEmpty()) world.remove(k);
        });
        if (world.isEmpty()) worlds.remove(c.box.world);
    }
}
