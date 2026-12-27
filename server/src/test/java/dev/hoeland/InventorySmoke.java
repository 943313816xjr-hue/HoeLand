package dev.hoeland;

import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiFunction;
import java.util.logging.Logger;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.conversations.Conversation;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;

/** Exercises real Bukkit 1.13.2 click/drag events on a fake server. Run in a separate JVM. */
public final class InventorySmoke {
    private static final UUID owner = UUID.randomUUID(), guest = UUID.randomUUID();
    private static final List<Runnable> queue = new ArrayList<>();
    private static final List<Player> players = new ArrayList<>();
    private static final ItemStack[] slots = new ItemStack[54];
    private static Menu menu;
    private static InventoryView view;
    private static Inventory top;
    private static Object holder;
    private static String title;
    private static int opens;
    private static int particles;
    private static UUID worldId=UUID.randomUUID();
    private static World world=mock(World.class,(fn,args)->{
        if (fn.equals("getUID")) return worldId;
        throw new AssertionError(fn);
    });
    private static Conversation conversation;
    private static Runnable timeout;
    private static void flush() {
        while (!queue.isEmpty()) queue.remove(0).run();
    }
    private static final BukkitScheduler scheduler = mock(BukkitScheduler.class,(fn,args)->{
        if(fn.equals("scheduleSyncDelayedTask")) {
            if ((Long)args[2]!=1200L) throw new AssertionError("60 second timer");
            timeout=(Runnable)args[1]; return 1;
        }
        if(fn.equals("cancelTask")) return null;
        throw new AssertionError(fn);
    });

    private static <T> T mock(Class<T> type, BiFunction<String,Object[],Object> call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                (self,method,args)->call.apply(method.getName(),args)));
    }
    private static Player player(UUID id) {
        return mock(Player.class,(name,args)->{
            switch(name) {
                case "getName": return id.equals(owner) ? "Owner" : "Guest";
                case "getUniqueId": return id;
                case "canSee": case "isOnline": return true;
                case "getWorld": return world;
                case "getEyeLocation": return new Location(world, 1, 2, 1);
                case "spawnParticle":
                    if(view!=null) throw new AssertionError("open view at first particle");
                    particles++;return null;
                case "getOpenInventory": return view;
                case "isConversing": return conversation!=null;
                case "beginConversation":
                    conversation=(Conversation)args[0]; conversation.outputNextPrompt(); return true;
                case "abandonConversation": conversation=null;return null;
                case "sendRawMessage": return null;
                case "updateInventory": return null;
                case "closeInventory":
                    if (view!=null) menu.close(new InventoryCloseEvent(view));
                    view = null;
                    return null;
                case "openInventory":
                    opens++;
                    if (view!=null) menu.close(new InventoryCloseEvent(view));
                    top = (Inventory)args[0];
                    view = new InventoryView() {
                        public Inventory getTopInventory() { return top; }
                        public Inventory getBottomInventory() { return null; }
                        public Player getPlayer() { return players.get(0); }
                        public InventoryType getType() { return InventoryType.CHEST; }
                    };
                    return view;
                case "sendMessage": return null;
                case "hasPermission": return "hoeland.claim".equals(args[0]);
                default: throw new AssertionError(name);
            }
        });
    }
    private static ItemMeta meta(String initial) {
        final String[] display = {initial};
        final ItemMeta[] self = {null};
        self[0] = mock(ItemMeta.class,(fn,a)->{
            if ("setDisplayName".equals(fn)) { display[0] = (String)a[0]; return null; }
            if ("getDisplayName".equals(fn)) return display[0] == null ? "" : display[0];
            if ("hasDisplayName".equals(fn)) return display[0]!=null;
            if ("clone".equals(fn)) return meta(display[0]);
            return null;
        });
        return self[0];
    }
    private static void server() {
        ItemFactory factory = mock(ItemFactory.class,(name,args)->{
            switch(name) {
                case "getItemMeta": case "asMetaFor":
                    return meta(null);
                case "clone":
                    return args[0];
                case "isApplicable": return true;
                case "equals": case "updateMaterial": return "updateMaterial".equals(name) ? args[1] : true;
                default: throw new AssertionError(name);
            }
        });
        Bukkit.setServer(mock(Server.class,(name,args)->{
            switch(name) {
                case "getLogger": return Logger.getAnonymousLogger();
                case "getName": case "getVersion": case "getBukkitVersion": return "HoeLandTest";
                case "getScheduler": return scheduler;
                case "getOnlinePlayers": return players;
                case "getItemFactory": return factory;
                case "createInventory":
                    Arrays.fill(slots,null);
                    holder = args[0];
                    title = (String)args[2];
                    top = mock(Inventory.class,(fn,a)->{
                        switch(fn) {
                            case "getSize": return slots.length;
                            case "getHolder": return holder;
                            case "setItem": slots[(int)a[0]] = (ItemStack)a[1]; return null;
                            case "getItem": return slots[(int)a[0]];
                            default: throw new AssertionError(fn);
                        }
                    });
                    return top;
                default: throw new AssertionError(name);
            }
        }));
    }
    private static void press(int slot,ClickType type) {
        InventoryClickEvent click = new InventoryClickEvent(view,InventoryType.SlotType.CONTAINER,slot,type,InventoryAction.PICKUP_ALL);
        menu.click(click);
        if (!click.isCancelled()) throw new AssertionError("inventory movement");
        if (type==ClickType.LEFT) queue.remove(0).run();
        if (!queue.isEmpty()) throw new AssertionError("invalid click");
    }
    private static byte[] renamePacket(int token,String name) {
        byte[] value=name.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return java.nio.ByteBuffer.allocate(5+value.length).put((byte)2).putInt(token).put(value).array();
    }
    private static void send(Player p,byte[] data) {
        menu.onRenamePayload(p,data);
        flush();
    }
    private static void popupChecks(Claims db,List<Claims.Claim> rows) throws Exception {
        Player p=players.get(0);
        menu.home(p,0);
        Menu.Page page=(Menu.Page)holder;
        int opened=opens;
        for(byte[] b:new byte[][]{null,{}, {1,-1},{1,54},{1,1,5},{1,31},{2,1},{3,0}})
            send(p,b);
        if(!page.buttons[4].title.contains("我的领地") || conversation!=null)throw new AssertionError("invalid payload");
        send(p,new byte[]{1,10});
        if(!page.buttons[4].title.contains("输入领地名") || !page.buttons[4].lore[1].equals("#"+rows.get(1).id)
                || conversation!=null || opens!=opened)throw new AssertionError("wrong popup session");
        int token=Integer.parseInt(page.buttons[4].lore[0]);
        byte[] first=renamePacket(token,"竹林小院");
        send(players.get(1),first);
        send(p,renamePacket(token+1,"越期"));
        send(p,java.util.Arrays.copyOf(first,54));
        byte[] bad=renamePacket(token,"x"); bad[5]=(byte)0xff;send(p,bad);
        if(page.buttons[4].lore.length!=4 || page.buttons[23]!=null)throw new AssertionError("invalid session, utf8 or oversize");
        send(p,renamePacket(token,"非法?"));
        if(page.buttons[4].lore.length<5 || page.buttons[23]!=null)throw new AssertionError("syntax check");
        press(21,ClickType.LEFT);
        send(p,new byte[]{1,1});
        send(p,first);
        if(page.buttons[23]!=null || !page.buttons[4].lore[1].equals("#"+rows.get(0).id))throw new AssertionError("stale token");
        token=Integer.parseInt(page.buttons[4].lore[0]);
        send(p,renamePacket(token,"第二块"));
        if(!page.buttons[4].lore[4].contains("同名") || !page.buttons[4].lore[5].equals("第二块"))throw new AssertionError("duplicate error");
        send(p,renamePacket(token,"溪谷e家"));
        send(p,renamePacket(token,"不应生效"));
        if(!page.buttons[4].title.contains("确认改名") || rows.get(0).renamed() || !page.buttons[4].lore[1].contains("溪谷e家"))
            throw new AssertionError("mutated before confirm or replayed");
        press(23,ClickType.LEFT);
        if(!rows.get(0).label().equals("溪谷e家") || !rows.get(1).label().equals("第二块") || opens!=opened)
            throw new AssertionError("wrong popup change");
        send(p,new byte[]{1,10});
        token=Integer.parseInt(page.buttons[4].lore[0]);
        p.closeInventory();
        send(p,renamePacket(token,"已关闭"));
        if(view!=null || !rows.get(1).label().equals("第二块"))throw new AssertionError("closed session");
        menu.home(p,0);
        System.out.println("PASS plugin popup session ownership, token, stale/closed, encoding, duplicate retry, single confirm and same inventory");
    }
    public static void main(String[] args) throws Exception {
        Path path = Files.createTempDirectory("hoeland-gui");
        try {
            server();
            players.add(player(owner)); players.add(player(guest));
            Claims db = new Claims(path);
            Claims.Claim claim = db.add(owner,"Owner","world",new Box(worldId,0,0,0,3,3,3));
            menu = new Menu(db,new Settings(new YamlConfiguration()),Logger.getAnonymousLogger(),queue::add);
            menu.bind(new Selector(db,new Settings(new YamlConfiguration()),Logger.getAnonymousLogger(),menu));
            menu.attach(mock(Plugin.class,(fn,a)->{
                if (fn.equals("getServer")) return Bukkit.getServer();
                if (fn.equals("isEnabled")) return true;
                throw new AssertionError(fn);
            }));
            menu.home(players.get(0),0);
            if (!Menu.TITLE.equals(title) || !"HoeLand · /home".equals(title)) throw new AssertionError("title");
            if (opens!=1) throw new AssertionError("open once");
            Inventory first = top;
            Object firstHolder = holder;
            press(0,ClickType.SHIFT_LEFT);
            press(0,ClickType.NUMBER_KEY);
            ItemStack item = new ItemStack(Material.STONE);
            InventoryDragEvent drag = new InventoryDragEvent(view,item,item,false,Collections.singletonMap(10,item));
            menu.drag(drag);
            if (!drag.isCancelled()) throw new AssertionError("drag");
            if (slots[4]==null || slots[4].getType()!=Material.GRASS_BLOCK) throw new AssertionError("main slot 4");
            press(31,ClickType.LEFT);
            if (top!=first || holder!=firstHolder || opens!=1) throw new AssertionError("reuse inventory");
            if (slots[4]==null || slots[4].getType()!=Material.BOOK) throw new AssertionError("subpage slot 4");
            for (int slot : new int[]{7,10,21}) press(slot,ClickType.LEFT);
            if (!claim.allows(guest,Right.STORAGE) || slots[30].getType()!=Material.LIME_WOOL
                    || slots[28].getType()!=Material.RED_WOOL) throw new AssertionError("toggle");
            press(49,ClickType.LEFT); press(23,ClickType.LEFT);
            if (!claim.members().isEmpty()) throw new AssertionError("remove");
            for (int slot : new int[]{1,19,49,21,49}) press(slot,ClickType.LEFT);
            if (claim.rules().enabled(Rules.Flag.PVP) || claim.rules().lockRightClick || !claim.allows(guest,Right.STORAGE))
                throw new AssertionError("environment or visitor buttons");
            if (top!=first || opens!=1) throw new AssertionError("reuse across pages");
            press(45,ClickType.LEFT); press(45,ClickType.LEFT); press(45,ClickType.LEFT);
            press(52,ClickType.LEFT);
            if (slots[4]==null || slots[4].getType()!=Material.CHEST || top!=first || opens!=1)
                throw new AssertionError("ID lookup page");
            for (char digit : claim.id.toCharArray()) {
                int i=Character.digit(digit,16);
                press(10+i/7*9+i%7,ClickType.LEFT);
            }
            press(51,ClickType.LEFT);
            if(slots[4].getType()!=Material.GRASS_BLOCK || slots[0].getType()!=Material.LIME_WOOL) throw new AssertionError("lookup own row");
            if(slots[1].getType()!=Material.NAME_TAG || slots[2].getType()!=Material.BARRIER) throw new AssertionError("row controls");
            if(slots[40]!=null) throw new AssertionError("restore hidden until renamed");
            press(50,ClickType.LEFT);
            if (slots[0]==null || slots[0].getType()!=Material.LIME_WOOL) throw new AssertionError("undo without recent claim");
            press(1, ClickType.LEFT);
            if(view!=null || conversation==null || conversation.isLocalEchoEnabled()) throw new AssertionError("private prompt");
            conversation.acceptInput("林中小屋");flush();
            if (claim.renamed() || slots[23].getType()!=Material.NAME_TAG) throw new AssertionError("rename preview");
            press(23, ClickType.LEFT);
            if (!"林中小屋".equals(new Claims(path).get(claim.id).label())) throw new AssertionError("confirmed name");
            if(slots[40].getType()!=Material.PAPER) throw new AssertionError("restore after rename");
            press(40,ClickType.LEFT); press(23,ClickType.LEFT);
            if (claim.renamed()) throw new AssertionError("restore");
            press(1, ClickType.LEFT); conversation.acceptInput("取消"); flush();
            if (conversation!=null || claim.renamed()) throw new AssertionError("cancel");
            menu.home(players.get(0)); press(1,ClickType.LEFT);
            timeout.run();flush();
            if (conversation!=null || claim.renamed() || view!=null) throw new AssertionError("timeout");
            menu.home(players.get(0));press(1,ClickType.LEFT);
            conversation.acceptInput("旧请求");menu.home(players.get(0));flush();
            if (slots[4].getType()!=Material.GRASS_BLOCK || claim.renamed()) throw new AssertionError("stale prompt");
            System.out.println("PASS Bukkit rename input, no echo, confirm, restore, cancel, timeout, stale input");
            UUID original=worldId;
            worldId=UUID.randomUUID();
            press(29,ClickType.LEFT);
            if(view==null || particles!=0) throw new AssertionError("different dimension");
            worldId=original;
            press(29,ClickType.LEFT);
            if(view!=null || particles==0) throw new AssertionError("show from home");
            System.out.println("PASS Show closes home before particles, keeps GUI in wrong dimension");
            for(int n=1;n<6;n++) db.add(owner,"Owner","world",new Box(worldId,n*10,0,0,n*10+3,3,3));
            List<Claims.Claim> rows = new ArrayList<>(db.owned(owner));
            rows.sort(Comparator.comparing(row -> row.id));
            menu.home(players.get(0),0);
            press(0,ClickType.LEFT);
            int[] deletes={2,11,20,30,38};
            for(int n=0;n<5;n++) {
                if(slots[n*9+1].getType()!=Material.NAME_TAG || slots[deletes[n]].getType()!=Material.BARRIER ||
                        slots[29].getType()!=Material.MAP) throw new AssertionError("action collision");
                press(deletes[n],ClickType.LEFT);
                if(slots[23].getType()!=Material.RED_WOOL) throw new AssertionError("no delete preview");
                press(21,ClickType.LEFT);
                if(slots[n*9].getType()!=Material.LIME_WOOL || db.owned(owner).size()!=6) throw new AssertionError("row cancel");
            }
            press(10,ClickType.LEFT);
            conversation.acceptInput("第二块");flush();press(23,ClickType.LEFT);
            if(!rows.get(1).label().equals("第二块") || rows.get(4).renamed()) throw new AssertionError("wrong rename");
            popupChecks(db,rows);
            press(46,ClickType.LEFT);
            press(2,ClickType.LEFT);press(21,ClickType.LEFT);
            if(slots[45]==null || slots[9]!=null) throw new AssertionError("page lost");
            press(45,ClickType.LEFT);
            press(30,ClickType.LEFT);press(23,ClickType.LEFT);
            if(db.owned(owner).size()!=5 || db.get(rows.get(3).id)!=null) throw new AssertionError("wrong delete");
            System.out.println("PASS all five row controls, pagination, unselected rename and confirmed deletion");
            System.out.println("PASS inventory render, reuse, clicks, shift, number key, drag, toggle and removal");
        } finally {
            try (DirectoryStream<Path> files=Files.newDirectoryStream(path)) {
                for (Path f:files) Files.delete(f);
            }
            Files.delete(path);
        }
    }
}
