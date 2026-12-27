package dev.hoeland;

import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.Event;
import dev.hoeland.Rules.Flag;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;

public final class Checks {
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }
    private static final UUID worldId = UUID.randomUUID(), owner = UUID.randomUUID();
    private static YamlConfiguration settings;
    private static int emitted, assertions;

    public static void main(String[] args) throws Exception {
        Path path = Files.createTempDirectory("hoeland-check");
        try {
            settings = new YamlConfiguration();
            settings.load(new java.io.InputStreamReader(Checks.class.getResourceAsStream("/config.yml"), "UTF-8"));
            Settings cfg = new Settings(settings);
            check(cfg.particles && cfg.protection && cfg.maxSide == 128, "config");
            org.bukkit.plugin.PluginDescriptionFile descriptor =
                    new org.bukkit.plugin.PluginDescriptionFile(Checks.class.getResourceAsStream("/plugin.yml"));
            check(descriptor.getMain().equals(HoeLand.class.getName()), "descriptor");
            check("2.0.0-beta.6".equals(descriptor.getVersion()), "version");
            check(descriptor.getCommands().containsKey("home") && descriptor.getCommands().containsKey("homeadmin")
                    && descriptor.getCommands().size()==2 && !descriptor.getCommands().containsKey("hoeland"), "home and homeadmin");
            new Outline();
            Box box = new Box(worldId, 16, 9, 3, -17, -60, -16);
            check(box.dx()==34 && box.dy()==70 && box.dz()==20 && box.volume()==47600, "inclusive");
            check(!box.fits(69) && box.fits(70), "side");
            Claims db = new Claims(path);
            Claims.Claim first = db.add(owner, "Tester", "主世界", box);
            check(db.at(worldId, -17,-60,-16)==first && db.at(worldId, 16,9,3)==first, "endpoints");
            check(db.at(worldId,-18,-60,-16)==null && db.at(worldId,0,10,0)==null, "outside");
            check(db.conflict(new Box(worldId,16,9,3,21,10,7))!=null, "shared block");
            check(db.conflict(new Box(UUID.randomUUID(),16,9,3,21,10,7))==null, "different world");
            db.add(owner,"Tester","主世界",new Box(worldId,16,10,3,16,10,3));
            Claims reload = new Claims(path);
            check(reload.count()==2 && reload.owned(owner).size()==2, "restart");
            check(reload.at(worldId,16,10,3).box.volume()==1, "single / stacked");
            check(reload.at(worldId,-1,-3,-4).worldName.equals("主世界"), "unicode");
            Claims.Claim kept = reload.get(first.id);
            check(!kept.hasHome(), "legacy claim without home");
            check(reload.home(owner, kept, 0, -3, -4), "save home");
            check(!reload.home(UUID.randomUUID(), kept, 0, -3, -4), "home owner only");
            check(!reload.home(owner, kept, 99, 0, 0), "home inside claim");
            Claims.Claim reloadedHome = new Claims(path).get(first.id);
            check(reloadedHome.hasHome() && reloadedHome.homeX==0 && reloadedHome.homeY==-3 && reloadedHome.homeZ==-4, "home persisted");
            check(reload.home(owner, kept, null, null, null) && !new Claims(path).get(first.id).hasHome(), "clear home");
            check(Claims.checkedName(" 农场_1 ")!=null && "农场_1".equals(Claims.checkedName(" 农场_1 ")), "trim name");
            check(Claims.checkedName("取消")==null && Claims.checkedName("a#b")==null && Claims.checkedName("§aHome")==null
                    && Claims.checkedName("一二三四五六七八九十甲乙丙")==null && Claims.checkedName("")==null, "reject invalid names");
            check("Home-1".equals(Claims.checkedName("Home-1")) && Claims.checkedName("my farm")!=null, "accept valid names");
            check(kept.label().equals("领地 #"+kept.id) && !kept.renamed(), "default label");
            check(reload.rename(owner, kept, "农场"), "rename");
            check(!reload.rename(UUID.randomUUID(), kept, "别人"), "rename owner only");
            check(!reload.rename(owner, kept, "取消") && kept.customName.equals("农场"), "rename rejects reserved");
            Claims.Claim otherOwned = null;
            for (Claims.Claim candidate : reload.owned(owner)) if (candidate != kept) otherOwned = candidate;
            check(otherOwned != null, "second claim");
            check(!reload.rename(owner, otherOwned, "农场") && !reload.rename(owner, otherOwned, "农场".toUpperCase()), "duplicate per owner");
            check(reload.rename(owner, otherOwned, "Farm") && !reload.rename(owner, kept, "farm"), "duplicate ignore case");
            check(reload.home(owner, kept, 0, -3, -4) && "农场".equals(new Claims(path).get(first.id).customName), "rename preserved on home write");
            check(reload.rename(owner, kept, "") && !new Claims(path).get(first.id).renamed(), "reset name");
            check(reload.rename(owner, kept, "北门"), "rename again");
            YamlConfiguration dirty = new YamlConfiguration();
            dirty.load(path.resolve(first.id+".yml").toFile());
            dirty.set("display-name", "坏#名");
            dirty.save(path.resolve(first.id+".yml").toFile());
            Claims.Claim ignored = new Claims(path).get(first.id);
            check(ignored!=null && !ignored.renamed() && ignored.box.contains(-1,-3,-4), "invalid saved name ignored");
            check(reload.rename(owner, kept, "北门"), "rename after ignore");
            check("北门".equals(new Claims(path).get(first.id).label()) && new Claims(path).get(first.id).shown().contains(first.id), "name persisted");
            check(reload.all().size()==2, "list all");
            reload.delete(reload.get(first.id));
            check(reload.conflict(box)==null && new Claims(path).count()==1, "delete");
            reload.delete(reload.owned(owner).get(0));
            Set<String> lines = new HashSet<>();
            int[] corners = {0};
            Box small = new Box(worldId,0,0,0,4,6,7);
            Outline.trace(small,2,3,4,160,1,(x,y,z,corner) -> {
                String key = "";
                if (x<0 || x>5) key+= x<0?"x":"X";
                if (y<0 || y>7) key+= y<0?"y":"Y";
                if (z<0 || z>8) key+= z<0?"z":"Z";
                if (corner) corners[0]++; else lines.add(key);
            });
            check(lines.size()==12 && corners[0]==8, "12 edges, 8 corners");
            Random random = new Random(3);
            for (int i=0;i<1000;i++) {
                int budget = 32+random.nextInt(180);
                int[] n = {0};
                Box b = new Box(worldId,0,0,0,random.nextInt(129),random.nextInt(129),random.nextInt(129));
                double px = random.nextInt(200)-25, py=random.nextInt(200)-25, pz=random.nextInt(200)-25;
                Outline.trace(b,px,py,pz,budget,i,(x,y,z,corner) -> {
                    n[0]++;
                    check((x-px)*(x-px)+(y-py)*(y-py)+(z-pz)*(z-pz) <= 900.0001,"distance");
                    assertions++;
                });
                check(n[0]<=budget,"particle budget");
            }
            check(assertions>0, "nonempty");
            System.out.println("PASS descriptor, config, dust, geometry, persistence, index, particle bounds");
            if (args.length != 0 && args[0].equals("events")) events(path);
        } finally {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(path)) {
                for (Path file:stream) Files.delete(file);
            }
            Files.delete(path);
        }
    }

    private interface Call { Object invoke(String name, Object[] args); }

    private static <T> T proxy(Class<T> type, Call f) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                (self,method,args) -> f.invoke(method.getName(),args)));
    }

    private static Block block(World w,int x,int y,int z) {
        return block(w,x,y,z,Material.STONE);
    }
    private static Block block(World w,int x,int y,int z, Material type) {
        return proxy(Block.class,(name,args) -> {
            switch(name) {
                case "getWorld": return w;
                case "getLocation": return new Location(w,x,y,z);
                case "getX": return x;
                case "getY": return y;
                case "getZ": return z;
                case "getType": return type;
                case "getBoundingBox": return new org.bukkit.util.BoundingBox(x,y,z,x+1,y+1,z+1);
                case "isPassable": return type != Material.STONE && type != Material.GRASS_BLOCK && type != Material.BEDROCK;
                case "getRelative": return block(w,x,y,z,type);
                default: throw new AssertionError(name);
            }
        });
    }
    private static boolean sneaking;
    private static Player player(World w, UUID id) {
        return playerAt(w,id,0,false);
    }
    private static Player playerAt(World w,UUID id,int x,boolean admin) {
        return proxy(Player.class,(name,args) -> {
            switch(name) {
                case "getWorld": return w;
                case "getName": return "Tester";
                case "getLocation": return new Location(w,x,2,0);
                case "getUniqueId": return id;
                case "getGameMode": return GameMode.SURVIVAL;
                case "isSneaking": return sneaking;
                case "isOnline": case "canSee": return true;
                case "closeInventory": return null;
                case "hasPermission": return admin || "hoeland.claim".equals(args[0]);
                case "getEyeLocation": return new Location(w, 1,5,1);
                case "spawnParticle": emitted++; return null;
                case "sendMessage": return null;
                case "getOpenInventory": case "updateInventory": case "teleport": return name.equals("teleport") ? true : null;
                default: throw new AssertionError(name);
            }
        });
    }
    private static boolean click(Selector sel, Player p, Block b, Action a) {
        PlayerInteractEvent e = new PlayerInteractEvent(p,a,new ItemStack(Material.WOODEN_HOE), b,BlockFace.UP, EquipmentSlot.HAND);
        sel.select(e);
        return e.isCancelled();
    }
    private static void events(Path path) throws Exception {
        World w = proxy(World.class,(name,args) -> {
            if ("getUID".equals(name)) return worldId;
            if ("getName".equals(name)) return "world";
            throw new AssertionError(name);
        });
        Player p = player(w, owner), other = player(w, UUID.randomUUID());
        Claims db = new Claims(path);
        TestMenu testMenu = new TestMenu(db, new ArrayList<Runnable>());
        Selector sel = new Selector(db,new Settings(settings),Logger.getAnonymousLogger(),testMenu);
        testMenu.bind(sel);
        Block a = block(w, 2,4,6), b = block(w,-3,0,-1), mid=block(w,0,2,3), out=block(w,0,-1,3);
        sneaking = true;
        check(!click(sel,p,a,Action.LEFT_CLICK_BLOCK),"sneak bypass");
        sneaking = false;
        check(click(sel,p,b,Action.RIGHT_CLICK_BLOCK) && db.count()==0, "no start");
        check(click(sel,p,a,Action.LEFT_CLICK_BLOCK), "cancel left");
        click(sel,p,block(w,160,0,0),Action.RIGHT_CLICK_BLOCK);
        check(db.count()==0,"reject oversize");
        check(click(sel,p,b,Action.RIGHT_CLICK_BLOCK) && db.count()==1,"auto claim");
        check(emitted>0,"player particles");
        check(db.at(worldId,0,2,3).box.volume()==240,"volume");
        click(sel,other,block(w,3,6,9),Action.LEFT_CLICK_BLOCK);
        click(sel,other,block(w,-4,-3,-5),Action.RIGHT_CLICK_BLOCK);
        check(db.count()==1,"overlap enclosing existing claim");
        Protection guard = new Protection(db);
        BlockBreakEvent own = new BlockBreakEvent(mid,p), outsider = new BlockBreakEvent(mid,other),
                below = new BlockBreakEvent(out,other);
        guard.breakBlock(own); guard.breakBlock(outsider); guard.breakBlock(below);
        check(!own.isCancelled() && outsider.isCancelled() && !below.isCancelled(),"3D protection");
        PlayerInteractEvent use = new PlayerInteractEvent(other,Action.RIGHT_CLICK_BLOCK,null,mid,BlockFace.UP,EquipmentSlot.HAND);
        guard.interact(use);
        check(use.isCancelled(),"interaction");
        BlockPlaceEvent place = new BlockPlaceEvent(mid,null,out,new ItemStack(Material.STONE),other,true,EquipmentSlot.HAND);
        guard.place(place);
        check(place.isCancelled(),"placing");
        BlockFromToEvent flow = new BlockFromToEvent(out,mid);
        guard.flow(flow);
        check(flow.isCancelled(),"flow");
        List<Block> blast = new ArrayList<>(Arrays.asList(mid,out));
        // The server constructs the event in production. Its constructors changed in 1.21.
        BlockExplodeEvent boom;
        try {
            boom = BlockExplodeEvent.class.getConstructor(Block.class,List.class,float.class).newInstance(out,blast,0.3f);
        } catch (NoSuchMethodException modern) {
            Class<?> result = Class.forName("org.bukkit.ExplosionResult");
            boom = BlockExplodeEvent.class.getConstructor(Block.class,BlockState.class,List.class,float.class,result)
                    .newInstance(out,null,blast,0.3f,result.getField("DESTROY").get(null));
        }
        guard.blast(boom);
        check(blast.size()==1 && blast.get(0)==out,"explosion");
        permissions(path,w,p,other,db,guard);
        landSettings(path,w,p,other,db,guard,boom);
        String id = db.owned(owner).get(0).id;
        check(!sel.deleteClaim(other, db.get(id)) && db.count()==1,"access and confirmation");
        check(id.equals(sel.recentUndo(p)), "undo window");
        check(!sel.undo(p, "ffffffff") && db.count()==1, "undo rejects other id");
        check(sel.undo(p, id) && db.count()==0 && new Claims(path).count()==0,"undo persisted");
        click(sel,p,a,Action.LEFT_CLICK_BLOCK);
        sel.cancel(p);
        click(sel,p,b,Action.RIGHT_CLICK_BLOCK);
        check(db.count()==0, "cancel");
        sel.onCommand(p,null,"home",new String[]{"delete", id, "confirm"});
        check(db.count()==0, "command has no subcommands");
        settings.set("max-claims", 1);
        settings.set("max-volume", 5);
        settings.set("particles.enabled", false);
        sel = new Selector(db,new Settings(settings),Logger.getAnonymousLogger(),testMenu);
        int saved = emitted;
        click(sel,p,a,Action.LEFT_CLICK_BLOCK);
        click(sel,p,b,Action.RIGHT_CLICK_BLOCK);
        check(db.count()==0,"max volume");
        click(sel,p,a,Action.RIGHT_CLICK_BLOCK);
        click(sel,p,b,Action.LEFT_CLICK_BLOCK);
        click(sel,p,b,Action.RIGHT_CLICK_BLOCK);
        check(db.count()==1 && db.at(worldId,2,4,6)!=null && emitted==saved,"max claims and disabled particles");
        check(sel.deleteClaim(p, db.owned(owner).get(0)) && db.count()==0,"confirmed delete");
        settings.set("allowed-worlds", Arrays.asList("another_world"));
        sel = new Selector(db,new Settings(settings),Logger.getAnonymousLogger(),testMenu);
        check(!click(sel,p,a,Action.LEFT_CLICK_BLOCK),"world whitelist");
        landing(path);
        adminMenu(path, w, p);
        System.out.println("PASS simulated clicks, claims, particles, protections, deletion, undo, cancel");
    }

    private static int buttonWith(Menu.Page page, String text) {
        for (int i = 0; i < page.buttons.length; i++) {
            Menu.Button button = page.buttons[i];
            if (button == null) continue;
            if (button.title.contains(text)) return i;
            if (button.lore != null) for (String line : button.lore) if (line.contains(text)) return i;
        }
        return -1;
    }

    private static void adminMenu(Path path, World w, Player ownerPlayer) throws Exception {
        Claims db = new Claims(path);
        Claims.Claim claim = db.add(owner, "Tester", "world", new Box(worldId, 40, 0, 40, 42, 2, 42));
        List<Runnable> queue = new ArrayList<>();
        TestMenu menu = new TestMenu(db, queue);
        Selector selector = new Selector(db, new Settings(settings), Logger.getAnonymousLogger(), menu);
        menu.bind(selector);
        menu.players.add(ownerPlayer);
        menu.admin(ownerPlayer);
        check(menu.visible == null, "non-admin cannot open admin");
        Player admin = playerAt(w, UUID.randomUUID(), 0, true);
        menu.players.add(admin);
        menu.admin(admin);
        check(menu.visible.buttons[4].title.contains("领地管理后台"), "admin home");
        java.util.function.IntConsumer press = slot -> {
            menu.dispatch(menu.visible, slot);
            check(queue.size() == 1, "admin slot " + slot);
            queue.remove(0).run();
        };
        int person = buttonWith(menu.visible, owner.toString());
        check(person >= 0, "lists claim owner");
        press.accept(person);
        check(menu.visible.buttons[4].title.contains("玩家领地管理"), "player page");
        check(menu.visible.buttons[19].title.contains("领地数量") && menu.visible.buttons[21].title.contains("最大边长")
                && menu.visible.buttons[23].title.contains("最大体积"), "limit buttons");
        press.accept(19);
        check(menu.visible.buttons[4].title.contains("输入上限"), "keypad");
        press.accept(31);
        press.accept(51);
        check(menu.visible.buttons[4].title.replaceAll("§.", "").startsWith("确认"), "confirm limit");
        press.accept(23);
        check(db.limits.get(owner, Limits.Field.COUNT, new Settings(settings)) == 8, "saved count limit");
        press.accept(29);
        check(menu.visible.buttons[4].title.contains("玩家领地列表"), "claim list");
        int row = buttonWith(menu.visible, claim.id);
        check(row >= 0, "lists claim");
        press.accept(row);
        check(menu.visible.buttons[4].title.contains("管理领地") && menu.visible.buttons[33] != null, "admin detail");
        press.accept(33);
        check(menu.visible.buttons[4].title.contains("确认删除领地"), "confirm delete");
        press.accept(23);
        check(db.get(claim.id) == null, "admin deleted claim");
        boolean[] allowed = {true};
        int[] closed = {0};
        Player revoked = proxy(Player.class, (name, args) -> {
            switch (name) {
                case "getWorld": return w;
                case "getName": return "Admin";
                case "getUniqueId": return UUID.fromString("00000000-0000-0000-0000-000000000099");
                case "isOnline": case "canSee": return true;
                case "hasPermission": return allowed[0] && "hoeland.admin".equals(args[0]) || "hoeland.claim".equals(args[0]);
                case "closeInventory": closed[0]++; return null;
                case "sendMessage": case "updateInventory": return null;
                default: throw new AssertionError(name);
            }
        });
        menu.admin(revoked);
        int target = buttonWith(menu.visible, owner.toString());
        menu.dispatch(menu.visible, target);
        check(queue.size() == 1, "pending admin click");
        allowed[0] = false;
        queue.remove(0).run();
        check(closed[0] > 0 && (menu.visible == null || !menu.visible.buttons[4].title.contains("玩家领地管理")), "revoked admin click");
        // Use an independent configuration: the event tests above temporarily restrict worlds.
        Settings base = new Settings(new org.bukkit.configuration.file.YamlConfiguration());
        Limits limits=db.limits;
        long stale=limits.revision(owner);
        check(limits.change(owner,"Tester",Limits.Field.SIDE,3,stale),"side override");
        check(!limits.change(owner,"Tester",Limits.Field.SIDE,7,stale),"reject concurrent edit");
        check(!limits.change(owner,"Tester",Limits.Field.SIDE,513,limits.revision(owner)),"side hard cap");
        check(limits.change(owner,"Tester",Limits.Field.VOLUME,9,limits.revision(owner)),"volume override");
        check(limits.change(owner,"Tester",Limits.Field.COUNT,1,limits.revision(owner)),"count override");
        Claims fresh = new Claims(path);
        Selector guarded = new Selector(fresh,base,Logger.getAnonymousLogger(),menu);
        check(fresh.limits.get(owner,Limits.Field.VOLUME,base)==9 && fresh.limits.get(UUID.randomUUID(),Limits.Field.VOLUME,base)==base.maxVolume,"persist and isolate");
        click(guarded,ownerPlayer,block(w,100,0,100),Action.LEFT_CLICK_BLOCK);
        click(guarded,ownerPlayer,block(w,103,0,100),Action.RIGHT_CLICK_BLOCK);
        check(fresh.owned(owner).isEmpty(),"side enforced");
        click(guarded,ownerPlayer,block(w,102,1,102),Action.RIGHT_CLICK_BLOCK);
        check(fresh.owned(owner).isEmpty(),"volume enforced");
        click(guarded,ownerPlayer,block(w,102,0,102),Action.RIGHT_CLICK_BLOCK);
        check(fresh.owned(owner).size()==1,"equal to cap accepted");
        click(guarded,ownerPlayer,block(w,120,0,100),Action.LEFT_CLICK_BLOCK);
        click(guarded,ownerPlayer,block(w,121,0,100),Action.RIGHT_CLICK_BLOCK);
        check(fresh.owned(owner).size()==1,"count enforced");
        Limits live=fresh.limits;
        check(live.change(owner,"Tester",Limits.Field.COUNT,0,live.revision(owner)), "pause new claims");
        check(fresh.owned(owner).size()==1 && live.reject(owner,base,0,claim.box)!=null, "pause retains protected land");
        check(live.change(owner,"Tester",Limits.Field.SIDE,null,live.revision(owner)) && live.get(owner,Limits.Field.SIDE,base)==base.maxSide && live.get(owner,Limits.Field.VOLUME,base)==9, "single reset");
        check(live.change(owner,"Tester",null,null,live.revision(owner)) && new Claims(path).limits.names().isEmpty(), "reset persisted");
        System.out.println("PASS actual quota enforcement via hoe, stale edits, zero count, persistence and resets");
        System.out.println("PASS admin navigation, limits, revocation and deletion");
    }

    private static void landing(Path path) throws Exception {
        Claims db = new Claims(path);
        Claims.Claim claim = db.add(owner,"Tester","world",new Box(worldId,0,64,0,6,70,6));
        WorldBorder border = proxy(WorldBorder.class,(name,args) -> {
            if ("isInside".equals(name)) return true;
            throw new AssertionError(name);
        });
        World world = proxy(World.class,(name,args) -> {
            switch(name) {
                case "getUID": return worldId;
                case "getName": return "world";
                case "getMaxHeight": return 256;
                case "getWorldBorder": return border;
                case "isChunkLoaded": return true;
                case "getChunkAt": return null;
                case "getBlockAt":
                    int x = (int)args[0], y = (int)args[1], z = (int)args[2];
                    Material type = y == 64 ? Material.STONE : Material.AIR;
                    if (x == 3 && z == 3 && y == 64) type = Material.LAVA;
                    return block(worldPlaceholder[0], x, y, z, type);
                default: throw new AssertionError(name);
            }
        });
        worldPlaceholder[0] = world;
        check(Landing.safe(world, claim, 1, 65, 1), "safe standing");
        check(!Landing.safe(world, claim, 3, 65, 3), "lava floor");
        check(!Landing.safe(world, claim, 1, 64, 1), "feet need air");
        Location found = Landing.find(world, claim);
        check(found != null && found.getBlockY()==65 && claim.box.contains(found.getBlockX(), found.getBlockY(), found.getBlockZ()), "search inside claim");
        check(db.home(owner, claim, 1, 65, 1), "store safe home");
        Location home = Landing.find(world, claim);
        check(home.getBlockX()==1 && home.getBlockZ()==1, "prefer saved home");
        db.delete(claim);
        System.out.println("PASS safe landing search, hazards and saved home");
    }

    private static final World[] worldPlaceholder = new World[1];

    static final class TestMenu extends Menu {
        Page visible;
        final List<Player> players = new ArrayList<>();
        TestMenu(Claims claims, List<Runnable> tasks) {
            super(claims,new Settings(settings),Logger.getAnonymousLogger(),tasks::add);
        }
        @Override void display(Page p) { visible = p; remember(p); }
        @Override boolean current(Page p) { return visible == p; }
        @Override boolean viewing(Page p) { return visible != null; }
        @Override Collection<Player> online() { return players; }
    }

    private static Inventory chestHalf(Block block) {
        Chest chest = proxy(Chest.class,(fn,args)->{
            if ("isPlaced".equals(fn)) return true;
            if ("getBlock".equals(fn)) return block;
            throw new AssertionError(fn);
        });
        return proxy(Inventory.class,(fn,args)->{
            if ("getHolder".equals(fn)) return chest;
            throw new AssertionError(fn);
        });
    }

    private static void permissions(Path path, World w, Player p, Player other, Claims db, Protection guard) throws Exception {
        List<Runnable> queue = new ArrayList<>();
        TestMenu menu = new TestMenu(db,queue);
        menu.players.add(p); menu.players.add(other);
        Selector command = new Selector(db,new Settings(settings),Logger.getAnonymousLogger(),menu);
        menu.bind(command);
        Claims.Claim c = db.owned(owner).get(0);
        UUID id = other.getUniqueId();
        check(new Claims(path).get(c.id).members().isEmpty(),"legacy claim without members");
        command.onCommand(other,null,"home",new String[]{"gui",c.id});
        check(menu.visible.buttons[13].type==Material.WOODEN_HOE,"not allowed into another owner's GUI");
        check("§b我的领地".equals(menu.visible.buttons[4].title),"main slot 4");
        command.onCommand(p,null,"home",new String[0]);
        check(menu.visible.buttons[0].type==Material.LIME_WOOL && menu.visible.buttons[31]!=null,"owned layout");
        check(menu.visible.buttons[13].type==Material.BOOK && menu.visible.buttons[21]!=null && menu.visible.buttons[24]!=null
                && menu.visible.buttons[29]!=null && menu.visible.buttons[33]!=null && menu.visible.buttons[35]!=null
                && menu.visible.buttons[40]==null && menu.visible.buttons[48]!=null && menu.visible.buttons[49]!=null
                && menu.visible.buttons[50]!=null && menu.visible.buttons[51]!=null && menu.visible.buttons[52]!=null
                && menu.visible.buttons[53]!=null,"main actions");
        check(menu.visible.buttons[10]==null && menu.visible.buttons[11]==null && menu.visible.buttons[22]==null && menu.visible.buttons[9]==null,"main empty slots");
        check(menu.visible.buttons[4].lore[0].contains("/"),"quota lore");
        check(menu.visible.buttons[0].title.contains(c.label()) && menu.visible.buttons[13].title.contains(c.label()),"main uses label");
        check(menu.visible.buttons[0].lore[menu.visible.buttons[0].lore.length-1].contains(c.id),"owned lore keeps id");
        menu.dispatch(menu.visible,31);
        check(queue.size()==1,"pending members");
        Runnable pending = queue.remove(0);
        command.onCommand(p,null,"home",new String[0]);
        pending.run();
        check(menu.visible.buttons[0].type==Material.LIME_WOOL && menu.visible.buttons[31].type==Material.PLAYER_HEAD,"stale action ignored");
        java.util.function.IntConsumer press = slot -> {
            menu.dispatch(menu.visible,slot);
            check(queue.size()==1,"menu slot "+slot);
            queue.remove(0).run();
        };
        menu.dispatch(menu.visible,-999);
        menu.dispatch(menu.visible,54);
        menu.dispatch(menu.visible,3);
        check(queue.isEmpty(),"ignored outside and empty clicks");
        check(menu.visible.buttons[1].type==Material.NAME_TAG && menu.visible.buttons[2].type==Material.BARRIER,"row controls");
        press.accept(2);
        check(db.get(c.id)==c && menu.visible.buttons[4].title.contains("确认删除"),"delete preview only");
        press.accept(21);
        check(db.get(c.id)==c && menu.visible.buttons[0].type==Material.LIME_WOOL,"delete cancel to home");
        check(db.rename(owner,c,"测试田") && db.rename(owner,c,""),"rename reset api");
        press.accept(31);
        check(!"我的领地".equals(menu.visible.buttons[4].title.replace("§b","")),"members slot 4");
        press.accept(7);
        check(menu.visible.buttons[10]!=null && menu.visible.buttons[11]==null,"own player excluded");
        press.accept(10);
        check(c.member(id).count()==0,"no implicit access");
        check(!db.edit(id,c,c.member(id),null) && !db.edit(owner,c,null,new Claims.Member(owner,"self")),"owner only");
        Claims.Member stale = c.member(id);
        menu.dispatch(menu.visible,30);
        menu.dispatch(menu.visible,30);
        check(queue.size()==1,"ignore repeated pending clicks");
        queue.remove(0).run();
        check(c.member(id).count()==1 && c.allows(id,Right.STORAGE) && menu.visible.buttons[30].type==Material.LIME_WOOL,"toggle on");
        check(!db.edit(owner,c,stale,null),"stale entry");
        Claims reload = new Claims(path);
        check(reload.get(c.id).allows(id,Right.STORAGE) && !reload.get(c.id).allows(id,Right.BREAK),"disk reload");
        Claims.Claim second = db.add(owner,"Tester","world",new Box(worldId,20,0,0,30,6,5));
        check(!second.allows(id,Right.STORAGE) && !c.allows(UUID.randomUUID(),Right.STORAGE),"per player and claim");
        Inventory left = chestHalf(block(w,2,2,3,Material.CHEST));
        Inventory right = chestHalf(block(w,3,2,3,Material.CHEST));
        DoubleChest doubleChest = new DoubleChest(proxy(DoubleChestInventory.class,(fn,args)->{
            if ("getLeftSide".equals(fn)) return left;
            if ("getRightSide".equals(fn)) return right;
            throw new AssertionError(fn);
        }));
        check(!guard.blocked(other,doubleChest),"chest across unclaimed boundary");
        db.delete(second);
        menu.players.clear();
        press.accept(45); press.accept(10);
        check(menu.visible.buttons[30].type==Material.LIME_WOOL,"offline member");
        press.accept(30);
        check(guard.blocked(other,doubleChest),"revoke access to double chest");
        Block mid=block(w,0,2,3), chest=block(w,0,2,3,Material.CHEST);
        for (Right enabled : Right.values()) {
            press.accept(19+enabled.ordinal());
            for (Right r : Right.values()) check(c.allows(id,r)==(enabled==r),"only "+enabled);
            BlockBreakEvent br = new BlockBreakEvent(mid,other), bc = new BlockBreakEvent(chest,other);
            guard.breakBlock(br); guard.breakBlock(bc);
            check(br.isCancelled()==(enabled!=Right.BREAK) && bc.isCancelled(),"break vs container");
            BlockPlaceEvent place = new BlockPlaceEvent(mid,null,mid,new ItemStack(Material.STONE),other,true,EquipmentSlot.HAND);
            guard.place(place);
            check(place.isCancelled()==(enabled!=Right.PLACE),"place event");
            if (!InventoryView.class.isInterface()) {
                PlayerInteractEvent placing = new PlayerInteractEvent(other,Action.RIGHT_CLICK_BLOCK,new ItemStack(Material.STONE),mid,BlockFace.UP,EquipmentSlot.HAND);
                guard.interact(placing);
                check(placing.isCancelled()==(enabled!=Right.PLACE),"placement against stone");
            }
            for (Material mat : Arrays.asList(Material.CHEST,Material.WHITE_SHULKER_BOX,Material.FURNACE,Material.OAK_DOOR,Material.OAK_FENCE_GATE,Material.OAK_TRAPDOOR,Material.LEVER,Material.STONE_BUTTON,Material.CRAFTING_TABLE)) {
                PlayerInteractEvent use = new PlayerInteractEvent(other,Action.RIGHT_CLICK_BLOCK,null,block(w,0,2,3,mat),BlockFace.UP,EquipmentSlot.HAND);
                guard.interact(use);
                check(use.isCancelled()==(enabled!=Protection.category(mat)),"access to "+mat);
            }
            org.bukkit.event.player.PlayerBucketFillEvent fill = new org.bukkit.event.player.PlayerBucketFillEvent(other,mid,BlockFace.UP,Material.BUCKET,new ItemStack(Material.WATER_BUCKET));
            guard.fill(fill);
            check(fill.isCancelled()==(enabled!=Right.BUCKET),"bucket");
            press.accept(28+enabled.ordinal());
        }
        press.accept(19); press.accept(21);
        BlockBreakEvent both = new BlockBreakEvent(chest,other);
        guard.breakBlock(both);
        check(!both.isCancelled(),"both storage and break");
        press.accept(49); press.accept(21);
        check(c.member(id)!=null,"cancel removal");
        press.accept(49); press.accept(23);
        check(c.member(id)==null && new Claims(path).get(c.id).member(id)==null,"confirmed removal persisted");
        menu.players.add(other);
        for (int i=0;i<30;i++) menu.players.add(player(w,UUID.randomUUID()));
        press.accept(7); press.accept(51);
        check(menu.visible.buttons[12]!=null && menu.visible.buttons[13]==null,"pagination");
        menu.dispatch(menu.visible,10);
        menu.visible = null;
        queue.remove(0).run();
        check(c.members().isEmpty(),"closed menu ignored");
        System.out.println("PASS GUI navigation, untrusted defaults, all seven rights, scope, removal, reload");
    }

    private static boolean hasDamageRegistry() {
        try { Class.forName("org.bukkit.damage.DamageSource",false,Checks.class.getClassLoader()); return true; }
        catch (ClassNotFoundException legacy) { return false; }
    }

    private static boolean blockedClick(Protection guard, Player p, Block b, EquipmentSlot hand) {
        PlayerInteractEvent e = new PlayerInteractEvent(p,b==null ? Action.RIGHT_CLICK_AIR : Action.RIGHT_CLICK_BLOCK,
                null,b,BlockFace.UP,hand);
        guard.rightClick(e);
        if (e.useItemInHand()==Event.Result.DENY) return true;
        if (b==null) return false;
        guard.interact(e);
        return e.isCancelled();
    }

    private static void landSettings(Path path,World w,Player p,Player guest,Claims db,Protection guard,BlockExplodeEvent boom) throws Exception {
        Claims.Claim c = db.owned(owner).get(0);
        List<Runnable> queue = new ArrayList<>();
        TestMenu menu = new TestMenu(db,queue);
        menu.members(p,c,0,0);
        java.util.function.IntConsumer press = slot -> {
            menu.dispatch(menu.visible,slot);
            check(queue.size()==1,"missing action "+slot);
            queue.remove(0).run();
        };
        press.accept(1);
        Rules original = c.rules();
        check(!db.configure(guest.getUniqueId(),c,original,original.toggleLock()),"no visitor edits");
        check(original.lockRightClick && original.guestCount()==0,"locked by default");
        for (Flag flag:Flag.values()) {
            check(c.rules().enabled(flag)==flag.defaultOn,"default "+flag);
            press.accept(19+flag.ordinal());
            check(c.rules().enabled(flag)!=flag.defaultOn,"flip "+flag);
        }
        check(!db.configure(owner,c,original,original.toggleLock()),"stale settings edit rejected");
        Claims.Claim another = db.add(owner,p.getName(),"world",new Box(worldId,9,0,0,14,6,4));
        Player outside = playerAt(w,UUID.randomUUID(),6,false);
        Player admin = playerAt(w,UUID.randomUUID(),0,true);
        Block mid = block(w,1,2,1), out = block(w,6,2,1), other = block(w,10,2,1);
        Block chest = block(w,1,2,1,Material.CHEST);
        Block door = block(w,1,2,1,Material.OAK_DOOR);
        CombatAndMobs combat = new CombatAndMobs(db);
        Projectile arrow = proxy(Projectile.class,(method,args)->outside);
        Monster zombie = proxy(Monster.class,(method,args)->mid.getLocation());
        Animals animal = proxy(Animals.class,(method,args)->mid.getLocation());
        check(combat.prevent(p,outside) && combat.prevent(outside,p) && combat.prevent(arrow,p),"no PVP across boundary");
        if (!InventoryView.class.isInterface() && !hasDamageRegistry()) {
            EntityDamageByEntityEvent hit = new EntityDamageByEntityEvent(outside,p,EntityDamageEvent.DamageCause.ENTITY_ATTACK,2.0);
            combat.damage(hit); check(hit.isCancelled(),"direct PVP damage");
        }
        check(!combat.prevent(p,p) && !combat.prevent(zombie,p) && !combat.prevent(p,animal),"not PVP");
        check(!combat.prevent(outside,playerAt(w,UUID.randomUUID(),11,false)),"PVP in other claim");
        CreatureSpawnEvent spawn = new CreatureSpawnEvent(zombie,CreatureSpawnEvent.SpawnReason.SPAWNER);
        CreatureSpawnEvent passive = new CreatureSpawnEvent(animal,CreatureSpawnEvent.SpawnReason.NATURAL);
        combat.spawn(spawn); combat.spawn(passive);
        check(spawn.isCancelled() && !passive.isCancelled(),"monster-only spawn prevention");
        EntityChangeBlockEvent grief = new EntityChangeBlockEvent(zombie,mid,null);
        combat.change(grief);
        check(grief.isCancelled(),"monster changes");
        BlockBurnEvent burn = new BlockBurnEvent(mid), burnOther = new BlockBurnEvent(other);
        guard.burn(burn); guard.burn(burnOther);
        check(!burn.isCancelled() && burnOther.isCancelled(),"separate burn flag");
        BlockIgniteEvent fire = new BlockIgniteEvent(mid,BlockIgniteEvent.IgniteCause.SPREAD,out);
        BlockIgniteEvent lava = new BlockIgniteEvent(mid,BlockIgniteEvent.IgniteCause.LAVA,out);
        BlockIgniteEvent manual = new BlockIgniteEvent(mid,BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL,p);
        guard.ignite(fire); guard.ignite(lava); guard.ignite(manual);
        check(fire.isCancelled() && lava.isCancelled() && !manual.isCancelled(),"spread vs manual");
        BlockSpreadEvent fireSpread = new BlockSpreadEvent(mid,out,proxy(BlockState.class,(method,args)->Material.FIRE));
        BlockSpreadEvent grassSpread = new BlockSpreadEvent(mid,out,proxy(BlockState.class,(method,args)->Material.GRASS_BLOCK));
        guard.spread(fireSpread); guard.spread(grassSpread);
        check(fireSpread.isCancelled() && !grassSpread.isCancelled(),"fire only");
        BlockFromToEvent liquid = new BlockFromToEvent(out,mid);
        guard.flow(liquid); check(!liquid.isCancelled(),"allowed inflow");
        boom.blockList().clear(); boom.blockList().addAll(Arrays.asList(mid,other,out));
        guard.blast(boom);
        check(boom.blockList().size()==2 && boom.blockList().get(0)==mid && boom.blockList().get(1)==out,"explosion per block");
        press.accept(49);
        for (Right r:Right.values()) press.accept(28+r.ordinal());
        check(menu.visible.buttons[30].type==Material.ORANGE_WOOL,"saved but right-click locked");
        check(c.rules().guestCount()==7 && another.rules().guestCount()==0,"claim scope");
        for (EquipmentSlot hand:Arrays.asList(EquipmentSlot.HAND,EquipmentSlot.OFF_HAND)) {
            check(blockedClick(guard,outside,chest,hand) && blockedClick(guard,guest,door,hand),"guest block lock");
            check(blockedClick(guard,guest,null,hand) && !blockedClick(guard,outside,null,hand),"air lock");
            check(!blockedClick(guard,p,chest,hand) && !blockedClick(guard,admin,chest,hand),"owner/admin");
        }
        PlayerInteractEntityEvent entity = new PlayerInteractEntityEvent(outside,animal,EquipmentSlot.OFF_HAND);
        guard.entityUse(entity); check(entity.isCancelled(),"entity right click");
        check(guard.blocked(outside,chestHalf(chest).getHolder()),"container lock");
        BlockBreakEvent mine = new BlockBreakEvent(chest,guest);
        guard.breakBlock(mine); check(mine.isCancelled(),"container mining with lock");
        press.accept(49);
        check(!blockedClick(guard,outside,chest,EquipmentSlot.HAND) && !guard.blocked(guest,chestHalf(chest).getHolder()),"restore configured access");
        press.accept(21);
        check(blockedClick(guard,guest,chest,EquipmentSlot.HAND) && !blockedClick(guard,guest,door,EquipmentSlot.HAND),"only revoke storage");
        Claims.Member member = new Claims.Member(guest.getUniqueId(),"Visitor").toggle(Right.STORAGE);
        check(db.edit(owner,c,null,member) && !c.allows(guest.getUniqueId(),Right.DOOR),"member overrides public");
        press.accept(49);
        check(!blockedClick(guard,guest,chest,EquipmentSlot.OFF_HAND) && !c.locked(guest.getUniqueId()),"trusted exemption");
        Claims.Claim reloaded = new Claims(path).get(c.id);
        check(reloaded.rules().lockRightClick && reloaded.rules().guestCount()==6 && reloaded.member(guest.getUniqueId()).has(Right.STORAGE),"member and rules persisted");
        for (Flag flag:Flag.values()) check(reloaded.rules().enabled(flag)!=flag.defaultOn,"persist "+flag);
        check(db.edit(owner,c,member,null) && c.locked(guest.getUniqueId()),"removed member becomes visitor");
        press.accept(45);
        check(!"§b我的领地".equals(menu.visible.buttons[4].title.replaceAll("§.","")),"subpage slot 4");
        for (Flag flag:Flag.values()) press.accept(28+flag.ordinal());
        check(!combat.prevent(p,outside),"re-enable PVP");
        db.delete(another);
        System.out.println("PASS environment switches, visitor settings, right-click lock, boundaries and persistence");
    }
}
