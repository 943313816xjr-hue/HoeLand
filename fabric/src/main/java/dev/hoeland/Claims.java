package dev.hoeland;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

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
        Rules rules() { return rules; }
        private String customName = "";
        String customName() { return customName; }
        boolean renamed() { return !customName.isEmpty(); }
        String label() { return renamed() ? customName : "领地 #" + id; }
        String shown() { return renamed() ? customName + " #" + id : label(); }
        private boolean homeSet;
        private int homeX, homeY, homeZ;
        boolean hasHome() { return homeSet; }
        int homeX() { return homeX; }
        int homeY() { return homeY; }
        int homeZ() { return homeZ; }
        String homeLabel() {
            return homeSet ? "(" + homeX + ", " + homeY + ", " + homeZ + ")" : "未设置";
        }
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
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.json")) {
            for (Path file : files) {
                try {
                    Data data = new Data();
                    data.load(file.toFile());
                    String id = file.getFileName().toString().replaceFirst("\\.json$", "");
                    if (!id.matches("[0-9a-f]{8}")) throw new IllegalArgumentException("invalid id");
                    Box b = new Box(UUID.fromString(data.getString("world")),
                            coord(data,"x0"), coord(data,"y0"), coord(data,"z0"),
                            coord(data,"x1"), coord(data,"y1"), coord(data,"z1"));
                    if (!b.fits(512) || conflict(b) != null) throw new IllegalArgumentException("invalid bounds or overlap");
                    Claim claim = new Claim(id, UUID.fromString(data.getString("owner")),
                            Objects.requireNonNull(data.getString("owner-name")),
                            Objects.requireNonNull(data.getString("world-name")), b);
                    claim.rules = Rules.read(data);
                    // Invalid or missing display names keep the default label and never block loading.
                    if (data.contains("display-name")) {
                        try {
                            String saved = NameRules.normalize(data.getString("display-name", ""));
                            if (saved != null) claim.customName = saved;
                        } catch (RuntimeException ignored) { /* Keep default name. */ }
                    }
                    // Optional home is ignored when missing or outside the claim, so 1.x files stay valid.
                    if (data.isInt("home-x") && data.isInt("home-y") && data.isInt("home-z")) {
                        int hx = data.getInt("home-x"), hy = data.getInt("home-y"), hz = data.getInt("home-z");
                        if (b.contains(hx, hy, hz)) {
                            claim.homeSet = true;
                            claim.homeX = hx;
                            claim.homeY = hy;
                            claim.homeZ = hz;
                        }
                    }

                    if (data.contains("members")) {
                        for (String key : data.keys("members")) {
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
                } catch (RuntimeException ex) {
                    throw new IOException("请检查领地文件 " + file, ex);
                }
            }
        }
    }

    private static int coord(Data data, String key) {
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

    boolean nameTaken(UUID owner, String name, String exceptId) {
        for (Claim other : owned(owner)) {
            if (other.id.equals(exceptId) || !other.renamed()) continue;
            if (other.customName.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    boolean rename(UUID actor, Claim c, String raw) throws IOException {
        String name = NameRules.normalize(raw);
        if (get(c.id) != c || !actor.equals(c.owner) || name == null || nameTaken(c.owner, name, c.id)) return false;
        String previous = c.customName;
        c.customName = name;
        try {
            save(c, c.members, c.rules);
            return true;
        } catch (IOException ex) {
            c.customName = previous;
            throw ex;
        }
    }

    boolean resetName(UUID actor, Claim c) throws IOException {
        if (get(c.id) != c || !actor.equals(c.owner)) return false;
        String previous = c.customName;
        c.customName = "";
        try {
            save(c, c.members, c.rules);
            return true;
        } catch (IOException ex) {
            c.customName = previous;
            throw ex;
        }
    }

    boolean setHome(UUID actor, Claim c, int x, int y, int z) throws IOException {
        if (get(c.id) != c || !actor.equals(c.owner) || !c.box.contains(x, y, z)) return false;
        boolean previous = c.homeSet;
        int px = c.homeX, py = c.homeY, pz = c.homeZ;
        c.homeSet = true;
        c.homeX = x;
        c.homeY = y;
        c.homeZ = z;
        try {
            save(c, c.members, c.rules);
            return true;
        } catch (IOException ex) {
            c.homeSet = previous;
            c.homeX = px;
            c.homeY = py;
            c.homeZ = pz;
            throw ex;
        }
    }

    private void save(Claim c, Map<UUID, Member> members, Rules rules) throws IOException {
        Data data = new Data();
        Box b = c.box;
        data.set("owner", c.owner.toString()); data.set("owner-name", c.ownerName);
        data.set("world", b.world.toString()); data.set("world-name", c.worldName);
        data.set("x0", b.x0); data.set("y0", b.y0); data.set("z0", b.z0);
        data.set("x1", b.x1); data.set("y1", b.y1); data.set("z1", b.z1);
        if (c.homeSet) {
            data.set("home-x", c.homeX);
            data.set("home-y", c.homeY);
            data.set("home-z", c.homeZ);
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
        Path target = directory.resolve(c.id + ".json");
        try {
            data.save(tmp.toFile());
            try { Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }

    void delete(Claim c) throws IOException {
        Files.delete(directory.resolve(c.id + ".json"));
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
