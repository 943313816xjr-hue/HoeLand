package dev.hoeland;

import dev.hoeland.Claims.Claim;
import dev.hoeland.Claims.Member;
import java.io.IOException;
import java.util.*;
import java.util.function.*;
import java.util.logging.*;
import net.minecraft.item.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.screen.*;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.text.Text;
import static dev.hoeland.Selector.tell;

/** Inventory actions are bound to a particular viewer and snapshot, never to titles or item names. */
class Menu  {
    static final String TITLE = "HoeLand · /home";
    private static final int PER_PAGE = 28;
    private static final int HOME_PAGE = 5;
    private static final int[] HOME_SLOTS = {0, 9, 18, 27, 36};
    private static final int[] RENAME_SLOTS = {1, 10, 19, 28, 37};
    private static final int[] DELETE_SLOTS = {2, 11, 20, 30, 38};
    private final Claims claims;
    private final Settings settings;
    private final boolean protection;
    private final Logger log;
    private final Consumer<Runnable> nextTick;
    private final MinecraftServer server;
    private Selector selector;
    private final Map<UUID, View> open = new HashMap<>();
    private final Map<UUID, Rename> renaming = new HashMap<>();
    private final Map<UUID, HomeState> homes = new HashMap<>();
    private final Map<UUID, AdminState> admins = new HashMap<>();

    Menu(MinecraftServer server, Claims claims, Settings settings, Logger log, Consumer<Runnable> nextTick) {
        this.server=server;
        this.claims=claims;
        this.settings=settings;
        this.protection=settings.protection;
        this.log=log;
        this.nextTick=nextTick;
    }

    void bind(Selector selector) { this.selector = selector; }

    static final class HomeState {
        String selected;
        int page;
        int allPage;
        boolean fromAll;
    }

    static final class Button {
        final Item type;
        final String title;
        final String[] lore;
        final Runnable action;
        Button(Item type, String title, Runnable action, String[] lore) {
            this.type = type; this.title = title; this.action = action; this.lore = lore;
        }
        ItemStack icon() {
            ItemStack item = new ItemStack(type);
            if (type==Items.PAPER && title.matches("§f[2-9]")) item.setCount(title.charAt(2)-'0');
            item.set(DataComponentTypes.CUSTOM_NAME,Text.literal(title));
            if (lore.length>0) item.set(DataComponentTypes.LORE,new LoreComponent(Arrays.stream(lore).map(x->(Text)Text.literal(x)).toList()));
            return item;
        }
    }

    static final class Page  {
        final ServerPlayerEntity viewer;
        final Button[] buttons = new Button[54];
        boolean busy;

        Page(ServerPlayerEntity viewer, boolean frame) {
            this.viewer = viewer;
            if (frame) {
                for (int i = 0; i < 9; i++) {
                    put(i, Items.GRAY_STAINED_GLASS_PANE, " ",null);
                    put(45+i, Items.GRAY_STAINED_GLASS_PANE, " ",null);
                }
            }
            put(53,Items.BARRIER, frame ? "§c关闭菜单" : "§c关闭", viewer::closeHandledScreen);
        }
        void put(int slot, Item type, String name, Runnable action, String... lore) {
            buttons[slot] = new Button(type,name,action,lore);
        }
        void back(Runnable action) { put(45, Items.ARROW, "§b返回上一级",action); }
    }

    private final class View extends GenericContainerScreenHandler {
        Page page;
        final SimpleInventory chest;
        View(int sync, PlayerInventory inventory, Page page, SimpleInventory chest) {
            super(ScreenHandlerType.GENERIC_9X6,sync,inventory,chest,6);
            this.page=page;
            this.chest=chest;
            fill(page);
        }
        void show(Page next) {
            this.page = next;
            fill(next);
            syncState();
        }
        private void fill(Page page) {
            for (int i=0;i<54;i++) chest.setStack(i, page.buttons[i]==null ? ItemStack.EMPTY : page.buttons[i].icon());
        }
        @Override public boolean canUse(PlayerEntity user) {return user==page.viewer;}
        @Override public ItemStack quickMove(PlayerEntity user,int slot) {return ItemStack.EMPTY;}
        @Override public void onSlotClick(int slot,int button,SlotActionType action,PlayerEntity user) {
            if (user==page.viewer && action==SlotActionType.PICKUP && button==0) dispatch(page,slot);
            nextTick.accept(()->{ if(user.currentScreenHandler==this) syncState(); });
        }
        @Override public void onClosed(PlayerEntity user) {
            open.remove(page.viewer.getUuid(), this);
            super.onClosed(user);
        }
    }

    void display(Page page) {
        View view = open.get(page.viewer.getUuid());
        if (view != null && page.viewer.currentScreenHandler == view) {
            view.show(page);
            return;
        }
        SimpleInventory chest = new SimpleInventory(54);
        View[] created = new View[1];
        page.viewer.openHandledScreen(new SimpleNamedScreenHandlerFactory(
            (id,inventory,player)->{
                View next = new View(id,inventory,page,chest);
                created[0] = next;
                return next;
            },Text.literal(TITLE)));
        if (created[0] != null && page.viewer.currentScreenHandler == created[0])
            open.put(page.viewer.getUuid(), created[0]);
    }

    void close(ServerPlayerEntity p) {
        Rename rename = renaming.remove(p.getUuid());
        if (rename != null) rename.previewing = true;
        View view = open.remove(p.getUuid());
        if ((view != null && p.currentScreenHandler == view) || (rename != null && p.currentScreenHandler == rename))
            p.closeHandledScreen();
        homes.remove(p.getUuid());
        admins.remove(p.getUuid());
    }

    Collection<ServerPlayerEntity> online() { return server.getPlayerManager().getPlayerList(); }
    boolean current(Page page) {
        View view = open.get(page.viewer.getUuid());
        return view != null && page.viewer.currentScreenHandler == view && view.page == page;
    }
    private boolean connected(ServerPlayerEntity p) {return server.getPlayerManager().getPlayer(p.getUuid())==p;}
    private HomeState state(ServerPlayerEntity p) { return homes.computeIfAbsent(p.getUuid(), u -> new HomeState()); }

    void dispatch(Page page, int slot) {
        if (page.busy || slot < 0 || slot >= page.buttons.length) return;
        Button button = page.buttons[slot];
        if (button == null || button.action == null) return;
        page.busy = true;
        nextTick.accept(() -> {
            page.busy = false;
            if (connected(page.viewer) && current(page)) button.action.run();
        });
    }

    private boolean owned(ServerPlayerEntity p, Claim c) {
        return c != null && c.owner.equals(p.getUuid()) && claims.get(c.id)==c;
    }

    private boolean valid(ServerPlayerEntity p, Claim c) {
        if (owned(p,c)) return true;
        tell(p,"§c只能管理自己仍持有的领地。");
        home(p, state(p).page);
        return false;
    }

    private boolean save(ServerPlayerEntity p, Claim c, Member old, Member replacement) {
        try {
            if (claims.edit(p.getUuid(),c,old,replacement)) return true;
            tell(p,"§e领地或成员已变更，请重新选择。");
        } catch (IOException ex) {
            log.log(Level.SEVERE,"写入领地权限失败 #" + c.id,ex);
            tell(p,"§c保存失败，原权限不变。请联系管理员。");
        }
        home(p, state(p).page);
        return false;
    }

    private static int slot(int index) { return 10 + (index/7)*9 + index%7; }
    private static int pageNumber(int requested, int count, int size) {
        if (count <= 0) return 0;
        return Math.max(0,Math.min(requested, (count-1)/size));
    }
    private void footer(Page page, int number, int count, IntConsumer go) {
        int last = count <= 0 ? 0 : (count-1)/PER_PAGE;
        if (number>0) page.put(47,Items.ARROW,"§b上一页",()->go.accept(number-1));
        if (number<last) page.put(51,Items.ARROW,"§b下一页",()->go.accept(number+1));
        page.put(49,Items.PAPER,"§f第 "+(number+1)+" / "+(last+1)+" 页",null,"§7共 "+count+" 项");
        if (!protection) page.put(0,Items.REDSTONE_BLOCK,"§c领地保护已关闭",null,"§7权限会保存，开启保护后生效");
    }

    private List<Claim> ownedList(ServerPlayerEntity p) {
        List<Claim> list = new ArrayList<>(claims.owned(p.getUuid()));
        list.sort(Comparator.comparing(c -> c.id));
        return list;
    }

    private Claim selected(ServerPlayerEntity p, List<Claim> list, int page) {
        HomeState s = state(p);
        Claim chosen = s.selected == null ? null : claims.get(s.selected);
        if (chosen != null && chosen.owner.equals(p.getUuid())) {
            int index = list.indexOf(chosen);
            if (index >= 0 && index / HOME_PAGE == page) return chosen;
        }
        if (list.isEmpty()) { s.selected = null; return null; }
        int start = page * HOME_PAGE;
        Claim first = list.get(Math.min(start, list.size()-1));
        s.selected = first.id;
        return first;
    }

    private String[] claimLore(Claim c) {
        return new String[] {
            c.worldName,
            "§7大小 §f" + c.box.size(),
            "§7" + c.box.range(),
            "§7编号 §f#" + c.id
        };
    }

    void home(ServerPlayerEntity p,int requested) {
        home(p, requested, state(p).selected);
    }

    void home(ServerPlayerEntity p, int requested, String selectedId) {
        if (selectedId != null) state(p).selected = selectedId;
        List<Claim> list = ownedList(p);
        int n = pageNumber(requested, list.size(), HOME_PAGE);
        state(p).page = n;
        state(p).fromAll = false;
        Claim pick = selected(p, list, n);
        Page page = new Page(p, false);
        page.put(4, Items.GRASS_BLOCK, "§b我的领地", null,
                "§7数量 §f" + list.size() + " / " + claims.limits.get(p.getUuid(), Limits.Field.COUNT, settings),
                "§7边长 §f" + claims.limits.get(p.getUuid(), Limits.Field.SIDE, settings)
                        + "  §7体积 §f" + claims.limits.get(p.getUuid(), Limits.Field.VOLUME, settings),
                protection ? "§7选择左侧领地后使用右侧操作" : "§c领地保护已关闭，权限仍会保存");
        if (list.isEmpty()) {
            page.put(13, Items.WOODEN_HOE, "§e还没有领地", null,
                    "§7主手木锄左键起点，右键对角方块",
                    "§7潜行可正常耕地");
        } else {
            for (int i = 0; i < HOME_PAGE && n * HOME_PAGE + i < list.size(); i++) {
                Claim c = list.get(n * HOME_PAGE + i);
                boolean on = pick != null && pick.id.equals(c.id);
                page.put(HOME_SLOTS[i], on ? Items.LIME_WOOL : Items.GRASS_BLOCK, "§a" + c.label(),
                        () -> home(p, n, c.id), claimLore(c));
                String row = c.shown();
                page.put(RENAME_SLOTS[i], Items.NAME_TAG, "§e领地改名", () -> rowRename(p, c),
                        "§7" + row, "§7在铁砧中输入新名称");
                page.put(DELETE_SLOTS[i], Items.BARRIER, "§c删除领地", () -> rowDelete(p, c),
                        "§7" + row, "§7需确认，解除保护后方块保留");
            }
            if (n > 0) page.put(45, Items.ARROW, "§b上一页", () -> home(p, n - 1, pick == null ? null : pick.id));
            if ((n + 1) * HOME_PAGE < list.size()) page.put(46, Items.ARROW, "§b下一页", () -> home(p, n + 1, pick == null ? null : pick.id));
            if (pick != null) fillSelected(page, p, pick, n);
        }
        page.put(48, Items.COMPASS, "§e脚下领地", () -> underfoot(p), "§7查看当前站立位置的领地");
        page.put(49, Items.BARRIER, "§e取消选点", () -> { selector.cancel(p); home(p, n); }, "§7清除未完成的圈地选点");
        Claim undo = selector.undoable(p);
        page.put(50, Items.TNT, "§e撤销圈地", () -> confirmUndo(p),
                undo == null ? "§7当前没有可撤销的领地" : "§7可撤销 " + undo.shown() + "，需确认");
        page.put(51, Items.BOOK, "§e圈地帮助", () -> help(p), "§7木锄圈地与菜单说明");
        if (HoeLand.admin(p)) page.put(52, Items.MAP, "§e全部领地", () -> all(p, 0), "§7按编号查看包括他人的领地");
        else page.put(52, Items.COMPASS, "§b编号查询", () -> lookup(p,""), "§7按八位领地编号查看");
        display(page);
    }

    private void fillSelected(Page page, ServerPlayerEntity p, Claim c, int n) {
        page.put(13, Items.BOOK, "§b" + c.label(), null,
                c.worldName,
                "§7大小 §f" + c.box.size(),
                "§7" + c.box.range(),
                "§7信任玩家 §b" + c.members().size(),
                "§7落点 §f" + c.homeLabel(),
                "§7编号 §f#" + c.id);
        page.put(21, Items.ENDER_PEARL, "§a回到领地", () -> confirmTeleport(p, c, n), "§7传送到自己的这块领地");
        page.put(24, Items.LODESTONE, "§e设置落点", () -> {
            if (!valid(p, c)) return;
            selector.setHome(p, c);
            home(p, n, c.id);
        }, "§7站在领地内，将当前位置记为落点");
        page.put(29, Items.SPYGLASS, "§b显示边界", () -> {
            if (claims.get(c.id) != c) { tell(p, "§e领地已不存在。"); home(p, n); return; }
            selector.showClaim(p, c, true);
        }, "§7关闭菜单并显示粒子边界");
        page.put(31, Items.PLAYER_HEAD, "§b信任玩家", () -> members(p, c, n, 0), "§7添加成员并设置权限");
        page.put(33, Items.COMPARATOR, "§e领地规则", () -> settings(p, c, n, 0, false, true, false), "§7对战、怪物、火焰、爆炸等");
        page.put(35, Items.IRON_DOOR, "§6访客权限", () -> settings(p, c, n, 0, true, true, false),
                "§7陌生玩家权限与右键限制",
                c.rules().lockRightClick ? "§a陌生玩家右键已锁定" : "§6陌生玩家右键按单项设置");
        if (c.renamed()) page.put(40, Items.PAPER, "§e恢复默认名", () -> confirmRestore(p, c, false),
                "§7" + c.label() + " #" + c.id, "§7恢复为 领地 #" + c.id, "§7需确认");
    }

    private void rowRename(ServerPlayerEntity p, Claim c) {
        if (!valid(p, c)) return;
        state(p).selected = c.id;
        openRename(p, c, false);
    }

    private void rowDelete(ServerPlayerEntity p, Claim c) {
        if (!valid(p, c)) return;
        state(p).selected = c.id;
        confirmDelete(p, c, false);
    }

    private void underfoot(ServerPlayerEntity p) {
        Claim c = selector.standing(p);
        if (c == null) {
            tell(p, "脚下没有领地。");
            home(p, state(p).page);
            return;
        }
        selector.showClaim(p, c);
        if (c.owner.equals(p.getUuid())) {
            List<Claim> list = ownedList(p);
            int index = list.indexOf(c);
            home(p, index < 0 ? 0 : index / HOME_PAGE, c.id);
        } else {
            tell(p, "这是 " + c.ownerName + " 的领地，无法管理。");
            details(p, c, true);
        }
    }

    private void help(ServerPlayerEntity p) {
        Page page = new Page(p, true);
        page.back(() -> home(p, state(p).page));
        page.put(4, Items.BOOK, "§b圈地帮助", null, "§7木锄圈地与 /home 菜单说明");
        page.put(20, Items.WOODEN_HOE, "§e如何圈地", null,
                "§7主手木锄左键选择起点",
                "§7再右键对角方块即可保存",
                "§7潜行时木锄仍可正常耕地");
        page.put(22, Items.GRASS_BLOCK, "§e如何管理", null,
                "§7输入 /home 打开本菜单",
                "§7左侧选择领地，右侧进行操作",
                "§7信任玩家、规则和访客权限在子页设置");
        page.put(24, Items.ENDER_PEARL, "§e传送与落点", null,
                "§7只能回到自己的领地",
                "§7可站在领地内设置落点",
                "§7落点不安全时会在中心附近寻找安全位置");
        page.put(31, Items.TNT, "§e撤销与删除", null,
                "§7新圈地 60 秒内可撤销，需确认",
                "§7删除领地会解除保护，方块保留");
        display(page);
    }

    private void confirmUndo(ServerPlayerEntity p) {
        Claim recent = selector.undoable(p);
        if (recent == null) {
            tell(p, "没有可撤销的领地。");
            home(p, state(p).page);
            return;
        }
        String expected = recent.id;
        Page page = new Page(p, true);
        page.back(() -> home(p, state(p).page));
        page.put(4, Items.TNT, "§c确认撤销", null, "§7将解除 " + recent.shown(), "§7方块保留，60 秒窗口内有效");
        page.put(21, Items.LIME_WOOL, "§a取消", () -> home(p, state(p).page));
        page.put(23, Items.RED_WOOL, "§c确认撤销 " + recent.shown(), () -> {
            Claim again = selector.undoable(p);
            if (again == null || !expected.equals(again.id) || !again.owner.equals(p.getUuid())) {
                tell(p, "§e可撤销的领地已变化，请重新确认。");
                home(p, state(p).page);
                return;
            }
            selector.undo(p, expected);
            home(p, 0);
        });
        display(page);
    }

    private void confirmTeleport(ServerPlayerEntity p, Claim c, int parent) {
        if (!valid(p, c)) return;
        Page page = new Page(p, true);
        page.back(() -> home(p, parent, c.id));
        page.put(4, Items.ENDER_PEARL, "§b确认传送", null,
                "§7目标 " + c.shown(),
                "§7世界 " + c.worldName,
                c.hasHome() ? "§7落点 " + c.homeLabel() : "§7未设置落点，将在中心附近寻找安全位置");
        page.put(21, Items.LIME_WOOL, "§a取消", () -> home(p, parent, c.id));
        page.put(23, Items.ENDER_PEARL, "§a确认回到 " + c.shown(), () -> teleport(p, c, parent));
        display(page);
    }

    private void teleport(ServerPlayerEntity p, Claim c, int parent) {
        if (!connected(p) || !owned(p, c)) {
            tell(p, "§c只能传送到自己仍持有的领地。");
            home(p, parent);
            return;
        }
        if (Teleport.worldOf(server, c) == null) {
            tell(p, "§c目标世界未加载，无法传送。");
            home(p, parent, c.id);
            return;
        }
        Teleport.Spot spot = Teleport.find(server, c);
        if (spot == null) {
            tell(p, "§c领地内找不到安全落点，未传送。请检查边界、高度或方块是否危险。");
            home(p, parent, c.id);
            return;
        }
        if (!owned(p, c) || !c.box.contains(spot.x, spot.y, spot.z)) {
            tell(p, "§e领地已变化，取消传送。");
            home(p, parent);
            return;
        }
        if (!Teleport.canStand(spot.world,c,spot.x,spot.y,spot.z)) {
            tell(p, "§c落点已不安全或领地已变化，未传送。");
            home(p, parent, c.id);
            return;
        }
        p.closeHandledScreen();
        if (Teleport.go(p, spot)) tell(p, "§a已传送到 " + c.shown() + "。");
        else tell(p, "§c传送失败，请稍后重试。");
    }

    private void lookup(ServerPlayerEntity p, String id) {
        Page page = new Page(p, true);
        page.back(() -> home(p,state(p).page));
        page.put(4, Items.CHEST, "§b按编号查询", null, "§7领地编号  §f#" + id + "________".substring(id.length()), "§7依次选择 8 位编号");
        for (int i=0;i<16;i++) {
            String digit=Integer.toHexString(i);
            page.put(slot(i), Items.PAPER, "§f"+digit, () -> {
                if (id.length()<8) lookup(p,id+digit);
            });
        }
        page.put(47, Items.ARROW, "§e退一位", () -> lookup(p,id.isEmpty() ? "" : id.substring(0,id.length()-1)));
        page.put(49, Items.REDSTONE, "§c清空", () -> lookup(p,""));
        if (id.length()==8) page.put(51, Items.COMPASS, "§a查询 #" + id, () -> {
            Claim c = claims.get(id);
            if (c==null) { tell(p,"未找到领地 #" + id); lookup(p,""); }
            else details(p,c,false);
        });
        display(page);
    }

    void all(ServerPlayerEntity p, int requested) {
        if (!HoeLand.admin(p)) { lookup(p,""); return; }
        List<Claim> list = claims.all();
        int n = pageNumber(requested, list.size(), PER_PAGE);
        state(p).allPage = n;
        Page page = new Page(p, true);
        page.back(() -> home(p, state(p).page));
        page.put(4, Items.MAP, "§b全部领地", null, "§7按编号查看，共 " + list.size() + " 块", "§7非领主不能管理");
        if (list.isEmpty()) page.put(22, Items.PAPER, "§7当前没有任何领地", null, "§7圈地后会出现在这里");
        for (int i = 0; i < PER_PAGE && n * PER_PAGE + i < list.size(); i++) {
            Claim c = list.get(n * PER_PAGE + i);
            boolean mine = c.owner.equals(p.getUuid());
            page.put(slot(i), mine ? Items.GRASS_BLOCK : Items.MAP, "§a" + c.label(), () -> details(p, c, true),
                    "§7领主 §f" + c.ownerName,
                    "§7世界 §f" + c.worldName,
                    "§7大小 §f" + c.box.size(),
                    "§7" + c.box.range(),
                    "§7编号 §f#" + c.id,
                    mine ? "§e点击查看详情" : "§7仅可查看");
        }
        footer(page, n, list.size(), v -> all(p, v));
        display(page);
    }

    private void details(ServerPlayerEntity p, Claim c, boolean fromAll) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "§e领地已不存在。");
            if (fromAll) all(p, state(p).allPage); else home(p, state(p).page);
            return;
        }
        state(p).fromAll = fromAll;
        boolean mine = c.owner.equals(p.getUuid());
        if (mine && !fromAll) {
            home(p, ownedList(p).indexOf(c) / HOME_PAGE, c.id);
            return;
        }
        boolean admin = HoeLand.admin(p);
        Page page = new Page(p, true);
        page.back(fromAll ? () -> all(p, state(p).allPage) : () -> home(p, state(p).page, mine ? c.id : state(p).selected));
        page.put(4, Items.WRITABLE_BOOK, "§b领地详情", null, "§7" + c.shown());
        page.put(13, Items.BOOK, "§b" + c.label(), null,
                c.worldName,
                "§7领主 §f" + c.ownerName,
                "§7大小 §f" + c.box.size(),
                "§7" + c.box.range(),
                "§7信任玩家 §b" + c.members().size(),
                mine ? "§7落点 §f" + c.homeLabel() : "§7仅领主可管理此领地",
                "§7编号 §f#" + c.id);
        page.put(29, Items.SPYGLASS, "§b显示边界", () -> {
            if (claims.get(c.id) != c) { tell(p, "§e领地已不存在。"); home(p, state(p).page); return; }
            selector.showClaim(p, c, true);
        });
        if (mine) {
            page.put(31, Items.PLAYER_HEAD, "§b信任玩家", () -> members(p, c, state(p).page, 0));
            page.put(33, Items.NAME_TAG, "§e领地改名", () -> openRename(p, c, fromAll),
                    "§7当前 " + c.shown(), "§7在铁砧中输入 1–12 个字","§7点击右侧纸张预览，不消耗经验");
            if (c.renamed()) page.put(35, Items.PAPER, "§e恢复默认名", () -> confirmRestore(p, c, fromAll),
                    "§7恢复为 领地 #" + c.id, "§7需确认");
            page.put(40, Items.ENDER_PEARL, "§a回到领地", () -> confirmTeleport(p, c, state(p).page));
        }
        if (mine || admin) {
            page.put(49, Items.TNT, "§c删除领地", () -> confirmDelete(p, c, fromAll),
                    "§7需确认，解除保护后方块保留",
                    mine ? "§7这是你的领地" : "§7管理员删除他人领地");
        }
        display(page);
    }

    private void openRename(ServerPlayerEntity p, Claim c, boolean fromAll) {
        if (!valid(p, c)) return;
        Rename[] created = new Rename[1];
        p.openHandledScreen(new SimpleNamedScreenHandlerFactory((sync, inventory, player) -> {
            Rename next = new Rename(sync, inventory, this, p, c, fromAll);
            created[0] = next;
            return next;
        }, Text.literal("领地改名")));
        if (created[0] != null && p.currentScreenHandler == created[0]) renaming.put(p.getUuid(), created[0]);
    }

    void previewRename(Rename rename) {
        final String typed = rename.typed();
        nextTick.accept(() -> {
            ServerPlayerEntity p = rename.viewer;
            if (!connected(p) || HoeLand.active == null || renaming.get(p.getUuid()) != rename || p.currentScreenHandler != rename)
                return;
            Claim c = rename.claim;
            if (!owned(p, c)) {
                tell(p, "§c只能给自己仍持有的领地改名。");
                rename.previewing = true;
                p.closeHandledScreen();
                home(p, state(p).page);
                return;
            }
            String reason = NameRules.rejectName(typed);
            String name = NameRules.normalize(typed);
            if (reason != null || name == null) {
                String plain = reason == null ? "名称无效。" : reason;
                tell(p, "§c" + plain);
                rename.showPreviewError(plain);
                return;
            }
            if (claims.nameTaken(c.owner, name, c.id)) {
                String plain = "你已有同名领地，请换一个名称。";
                tell(p, "§c" + plain);
                rename.showPreviewError(plain);
                return;
            }
            if (c.renamed() && c.customName().equals(name)) {
                String plain = "名称没有变化。";
                tell(p, "§e" + plain);
                rename.showPreviewError(plain);
                return;
            }
            rename.previewing = true;
            p.closeHandledScreen();
            confirmRename(p, c, rename.fromAll, name);
        });
    }

    void closedRename(Rename rename) {
        renaming.remove(rename.viewer.getUuid(), rename);
        if (rename.previewing) return;
        nextTick.accept(() -> {
            ServerPlayerEntity p = rename.viewer;
            if (!connected(p) || HoeLand.active == null) return;
            if (p.currentScreenHandler != p.playerScreenHandler) return;
            if (claims.get(rename.claim.id) == rename.claim) details(p, rename.claim, rename.fromAll);
            else home(p, state(p).page);
        });
    }

    private void confirmRename(ServerPlayerEntity p, Claim c, boolean fromAll, String name) {
        if (!owned(p, c)) {
            tell(p, "§c只能给自己仍持有的领地改名。");
            home(p, state(p).page);
            return;
        }
        Page page = new Page(p, true);
        page.back(() -> details(p, c, fromAll));
        page.put(4, Items.NAME_TAG, "§b确认改名", null,
                "§7旧名称 " + c.label(),
                "§7新名称 " + name,
                "§7编号 #" + c.id, c.worldName);
        page.put(21, Items.LIME_WOOL, "§a取消", () -> details(p, c, fromAll));
        page.put(23, Items.NAME_TAG, "§a确认改名", () -> applyRename(p, c, fromAll, name));
        display(page);
    }

    private void applyRename(ServerPlayerEntity p, Claim c, boolean fromAll, String name) {
        if (!connected(p) || HoeLand.active == null || !owned(p, c)) {
            tell(p, "§c只能给自己仍持有的领地改名。");
            home(p, state(p).page);
            return;
        }
        String reason = NameRules.rejectName(name);
        if (reason != null) {
            tell(p, "§c" + reason);
            details(p, c, fromAll);
            return;
        }
        if (claims.nameTaken(c.owner, name, c.id)) {
            tell(p, "§c你已有同名领地，请换一个名称。");
            details(p, c, fromAll);
            return;
        }
        try {
            if (!claims.rename(p.getUuid(), c, name)) {
                tell(p, "§e领地已变化，请重新选择。");
                home(p, state(p).page);
                return;
            }
            tell(p, "§a领地 #" + c.id + " 已改名为「" + name + "」。");
            details(p, c, fromAll);
        } catch (IOException ex) {
            log.log(Level.SEVERE, "写入领地名称失败 #" + c.id, ex);
            tell(p, "§c保存失败，原名称不变。请联系管理员。");
            details(p, c, fromAll);
        }
    }

    private void confirmRestore(ServerPlayerEntity p, Claim c, boolean fromAll) {
        if (!valid(p, c)) return;
        if (!c.renamed()) {
            details(p, c, fromAll);
            return;
        }
        Page page = new Page(p, true);
        page.back(() -> details(p, c, fromAll));
        page.put(4, Items.PAPER, "§b确认恢复默认名", null,
                "§7当前 " + c.shown(),
                "§7将恢复为 领地 #" + c.id);
        page.put(21, Items.LIME_WOOL, "§a取消", () -> details(p, c, fromAll));
        page.put(23, Items.PAPER, "§a确认恢复默认名", () -> applyRestore(p, c, fromAll));
        display(page);
    }

    private void applyRestore(ServerPlayerEntity p, Claim c, boolean fromAll) {
        if (!connected(p) || HoeLand.active == null || !owned(p, c)) {
            tell(p, "§c只能管理自己仍持有的领地。");
            home(p, state(p).page);
            return;
        }
        try {
            if (!claims.resetName(p.getUuid(), c)) {
                tell(p, "§e领地已变化，请重新选择。");
                home(p, state(p).page);
                return;
            }
            tell(p, "§a已恢复默认名 " + c.shown() + "。");
            details(p, c, fromAll);
        } catch (IOException ex) {
            log.log(Level.SEVERE, "恢复领地名称失败 #" + c.id, ex);
            tell(p, "§c保存失败，原名称不变。请联系管理员。");
            details(p, c, fromAll);
        }
    }

    private void confirmDelete(ServerPlayerEntity p, Claim c, boolean fromAll) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "§e领地已不存在。");
            home(p, state(p).page);
            return;
        }
        if (!c.owner.equals(p.getUuid()) && !HoeLand.admin(p)) {
            tell(p, "§c你无权删除这块领地。");
            details(p, c, fromAll);
            return;
        }
        Page page = new Page(p, true);
        page.back(() -> details(p, c, fromAll));
        page.put(4, Items.TNT, "§c确认删除", null,
                "§7名称 " + c.label(),
                "§7编号 #" + c.id,
                "§7世界 " + c.worldName,
                "§7" + c.box.range(),
                "§7确认后解除保护，方块保留");
        page.put(21, Items.LIME_WOOL, "§a取消", () -> details(p, c, fromAll));
        page.put(23, Items.RED_WOOL, "§c确认删除 " + c.shown(), () -> {
            if (claims.get(c.id) != c) {
                tell(p, "§e领地已不存在。");
                home(p, state(p).page);
                return;
            }
            if (!c.owner.equals(p.getUuid()) && !HoeLand.admin(p)) {
                tell(p, "§c你无权删除这块领地。");
                details(p, c, fromAll);
                return;
            }
            selector.delete(p, c);
            if (fromAll) all(p, state(p).allPage); else home(p, state(p).page);
        });
        display(page);
    }

    void members(ServerPlayerEntity p, Claim c, int parent, int requested) {
        if (!valid(p,c)) return;
        List<Member> list = new ArrayList<>(c.members());
        list.sort(Comparator.comparing(m -> m.name,String.CASE_INSENSITIVE_ORDER));
        int n = pageNumber(requested,list.size(), PER_PAGE);
        Page page = new Page(p, true);
        page.back(()->home(p,parent,c.id));
        page.put(4,Items.PLAYER_HEAD,"§b信任玩家",null,"§7"+c.shown(),"§7"+c.box.range(),"§7权限仅对这块领地生效");
        page.put(1,Items.COMPARATOR,"§e领地设置",()->settings(p,c,parent,n,false,false,false),
                "§7玩家对战、怪物生成、火焰、爆炸等","§7陌生玩家权限与右键限制",
                c.rules().lockRightClick ? "§a陌生玩家右键已锁定" : "§6陌生玩家右键按单项设置");
        Runnable add = ()->pick(p,c,parent,n,0);
        page.put(7,Items.EMERALD,"§a添加信任玩家",add,"§7从在线玩家中选择","§7初始权限全部关闭");
        if (list.isEmpty()) page.put(22,Items.EMERALD,"§a添加第一位信任玩家",add,"§7选择在线玩家，再逐项授权");
        for (int i=0; i<PER_PAGE && n*PER_PAGE+i<list.size(); i++) {
            Member m = list.get(n*PER_PAGE+i);
            page.put(slot(i),Items.PLAYER_HEAD,"§b"+m.name,()->edit(p,c,parent,n,m),
                    "§7已开启 §f"+m.count()+" / "+Right.values().length,"§7玩家 ID §8"+m.id.toString().substring(0,8),"","§e点击设置权限或移除");
        }
        footer(page,n,list.size(),v->members(p,c,parent,v));
        display(page);
    }

    private void pick(ServerPlayerEntity p,Claim c,int parent,int memberPage,int requested) {
        if (!valid(p,c)) return;
        List<ServerPlayerEntity> choices = new ArrayList<>();
        for (ServerPlayerEntity who : online()) {
            if (!who.getUuid().equals(c.owner) && c.member(who.getUuid())==null && !who.isSpectator()) choices.add(who);
        }
        choices.sort(Comparator.comparing(x->x.getGameProfile().name(),String.CASE_INSENSITIVE_ORDER));
        int n = pageNumber(requested,choices.size(), PER_PAGE);
        Page page = new Page(p, true);
        page.back(()->members(p,c,parent,memberPage));
        page.put(4,Items.COMPASS,"§b添加信任玩家",()->pick(p,c,parent,memberPage,n),"§7点击刷新在线列表","§7已隐藏领主和已添加的玩家");
        page.put(8,Items.COMPASS,"§b刷新在线列表",()->pick(p,c,parent,memberPage,n),"§7已隐藏领主和已添加的玩家");
        if (choices.isEmpty()) page.put(22,Items.PAPER,"§7暂无可添加的在线玩家",null,"§7对方上线后点击指南针刷新");
        for (int i=0; i<PER_PAGE && n*PER_PAGE+i<choices.size(); i++) {
            ServerPlayerEntity who = choices.get(n*PER_PAGE+i);
            page.put(slot(i),Items.PLAYER_HEAD,"§a"+who.getGameProfile().name(),()->{
                if (!connected(who) || who.isSpectator()) {
                    tell(p,"§e该玩家已不在在线列表。");
                    pick(p,c,parent,memberPage,n);
                    return;
                }
                Member m = new Member(who.getUuid(),who.getGameProfile().name());
                if (save(p,c,null,m)) {
                    tell(p,"§a已添加 "+m.name+"，请按需开启权限。");
                    edit(p,c,parent,memberPage,m);
                }
            },"§7玩家 ID §8"+who.getUuid().toString().substring(0,8),"§e点击添加并设置权限");
        }
        footer(page,n,choices.size(),v->pick(p,c,parent,memberPage,v));
        display(page);
    }

    private void edit(ServerPlayerEntity p, Claim c, int parent, int n, Member m) {
        if (!valid(p,c)) return;
        if (c.member(m.id)!=m) { members(p,c,parent,n); return; }
        Page page = new Page(p, true);
        page.back(()->members(p,c,parent,n));
        page.put(4,Items.PLAYER_HEAD,"§b权限设置",null,
                "§7"+m.name+" · #"+c.id,
                "§7已开启 §f"+m.count()+" / "+Right.values().length,
                protection ? "§7点击图标或下方羊毛，自动保存" : "§c保护已关闭，保存后暂不生效");
        for (Right r : Right.values()) {
            boolean enabled = m.has(r);
            Runnable toggle = ()->{
                Member next = m.toggle(r);
                if (save(p,c,m,next)) edit(p,c,parent,n,next);
            };
            switchButton(page,r.ordinal(),r.icon,r.title,r.detail,enabled,toggle);
        }
        page.put(49,Items.REDSTONE_BLOCK,"§c移除信任玩家",()->confirm(p,c,parent,n,m),"§7需确认，移除后使用陌生玩家权限");
        display(page);
    }

    private void switchButton(Page page,int index,Item icon,String title,String detail,boolean enabled,Runnable toggle) {
        String status = enabled ? "§a已允许" : "§c已禁止";
        String hint = enabled ? "§e点击关闭" : "§e点击开启";
        page.put(19+index,icon,"§f"+title+"  "+status,toggle,"§7"+detail,hint);
        page.put(28+index,enabled ? Items.LIME_WOOL : Items.RED_WOOL,status+" §f· "+title,toggle,hint);
    }

    private void settings(ServerPlayerEntity p,Claim c,int parent,int n,boolean visitors,boolean fromHome,boolean fromRules) {
        if (!valid(p,c)) return;
        Rules before = c.rules();
        Page page = new Page(p, true);
        Runnable environment = ()->settings(p,c,parent,n,false,fromHome,false);
        Runnable publicRights = ()->settings(p,c,parent,n,true,fromHome,true);
        page.back(visitors ? (fromRules ? environment : ()->home(p,parent,c.id)) : (fromHome ? ()->home(p,parent,c.id) : ()->members(p,c,parent,n)));
        page.put(4,Items.BOOK, visitors ? "§b访客权限" : "§b领地规则",null,
                "§7"+c.shown(),
                visitors ? "§7仅影响不在信任名单中的玩家" : "§7绿色允许，红色禁止。只影响此领地",
                protection ? "§7左键切换，自动保存" : "§c保护已关闭，设置暂不生效");
        Consumer<Rules> change = next -> {
            try {
                if (!owned(p,c) || c.rules() != before) {
                    tell(p,"§e领地或设置已变化，请重新选择。");
                    home(p,parent);
                    return;
                }
                if (claims.configure(p.getUuid(),c,before,next)) {
                    settings(p,c,parent,n,visitors,fromHome,fromRules);
                    return;
                }
                tell(p,"§e领地或设置已变化，请重新选择。");
            } catch (IOException ex) {
                log.log(Level.SEVERE,"写入领地设置失败 #"+c.id,ex);
                tell(p,"§c写入失败，原设置不变。请联系管理员。");
            }
            home(p,parent);
        };
        if (visitors) {
            for (Right r : Right.values()) {
                Runnable toggle = ()->change.accept(before.toggle(r));
                if (before.lockRightClick && before.allowsGuest(r) && r != Right.BREAK) {
                    String hint = r==Right.SWITCH ? "§7压力板仍可触发" : r==Right.USE ? "§7非右键交互仍可用" : "§7解除右键限制后生效";
                    page.put(19+r.ordinal(),r.icon,"§f"+r.title+"  §6右键已锁定",toggle,"§7"+r.detail,hint,"§e点击取消授权");
                    page.put(28+r.ordinal(),Items.ORANGE_WOOL,"§6已选 · 右键已锁定",toggle,hint,"§e点击取消授权");
                } else switchButton(page,r.ordinal(),r.icon,r.title,r.detail,before.allowsGuest(r),toggle);
            }
            page.put(49,Items.IRON_DOOR,before.lockRightClick ? "§c陌生玩家右键 · 已禁止" : "§a陌生玩家右键 · 按单项权限",
                    ()->change.accept(before.toggleLock()),
                    "§7主副手均受限，包括进食、拉弓","§7优先于上方单项设置，不清空已选权限",
                    before.lockRightClick ? "§e点击解除限制" : "§e点击禁止所有右键");
            if (before.lockRightClick) page.put(13,Items.REDSTONE_TORCH,"§6右键已锁定",null,
                    "§7橙色为已选权限，右键操作暂不生效","§7点击底部铁门解除限制");
        } else {
            for (Rules.Flag f : Rules.Flag.values()) {
                switchButton(page,f.ordinal(),f.icon,f.title,f.detail,before.enabled(f),()->change.accept(before.toggle(f)));
            }
            page.put(49,Items.PLAYER_HEAD,"§e陌生玩家默认权限",publicRights,
                    "§7已选 "+before.guestCount()+" / "+Right.values().length+" 项",
                    before.lockRightClick ? "§a陌生玩家右键已锁定" : "§6右键按单项权限处理","§e点击设置权限与右键限制");
        }
        display(page);
    }

    private void confirm(ServerPlayerEntity p,Claim c,int parent,int n,Member m) {
        if (!valid(p,c)) return;
        Page page = new Page(p, true);
        page.back(()->edit(p,c,parent,n,m));
        page.put(4,Items.PLAYER_HEAD,"§c确认移除",null,"§7"+m.name,"§7移除后将按本领地的陌生玩家权限处理");
        page.put(21,Items.LIME_WOOL,"§a取消，保留信任",()->edit(p,c,parent,n,m));
        page.put(23,Items.RED_WOOL,"§c确认移除 "+m.name,()->{
            if (save(p,c,m,null)) {
                tell(p,"已从 "+c.shown()+" 移除 "+m.name+"。");
                members(p,c,parent,n);
            }
        });
        display(page);
    }

    static final class AdminState {
        int listPage;
        int claimsPage;
        UUID target;
        String targetName = "";
        Limits.Field field;
        String digits = "";
    }

    private AdminState adminState(ServerPlayerEntity p) {
        return admins.computeIfAbsent(p.getUuid(), u -> new AdminState());
    }

    private boolean stillAdmin(ServerPlayerEntity p) {
        if (connected(p) && HoeLand.active != null && HoeLand.admin(p) && claims.limits != null) return true;
        if (connected(p)) {
            tell(p, "§c没有管理员权限。");
            p.closeHandledScreen();
        }
        return false;
    }

    private String limitText(Limits.Field field, int value) {
        return field == Limits.Field.COUNT && value == 0 ? "0（禁止新建）" : String.valueOf(value);
    }

    void admin(ServerPlayerEntity p) {
        admin(p, 0);
    }

    private void admin(ServerPlayerEntity p, int requested) {
        if (!stillAdmin(p)) return;
        Map<UUID, String> people = new LinkedHashMap<>();
        for (ServerPlayerEntity who : online()) people.put(who.getUuid(), who.getGameProfile().name());
        for (Claim claim : claims.all()) people.putIfAbsent(claim.owner, claim.ownerName);
        for (Map.Entry<UUID, String> extra : claims.limits.names().entrySet())
            people.putIfAbsent(extra.getKey(), extra.getValue() == null ? extra.getKey().toString() : extra.getValue());
        List<Map.Entry<UUID, String>> list = new ArrayList<>(people.entrySet());
        list.sort(Comparator.<Map.Entry<UUID, String>, String>comparing(e -> e.getValue() == null ? "" : e.getValue(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(e -> e.getKey().toString()));
        int n = pageNumber(requested, list.size(), PER_PAGE);
        adminState(p).listPage = n;
        Page page = new Page(p, true);
        page.back(p::closeHandledScreen);
        page.put(4, Items.COMMAND_BLOCK, "领地管理后台", null, "§7选择玩家后可调整上限或管理领地", "§7共 " + list.size() + " 人");
        if (list.isEmpty()) page.put(22, Items.PAPER, "§7当前没有可管理的玩家", null, "§7在线玩家、领主和上限覆盖会出现在这里");
        for (int i = 0; i < PER_PAGE && n * PER_PAGE + i < list.size(); i++) {
            Map.Entry<UUID, String> entry = list.get(n * PER_PAGE + i);
            UUID id = entry.getKey();
            String name = entry.getValue() == null || entry.getValue().isBlank() ? id.toString() : entry.getValue();
            int count = claims.owned(id).size();
            page.put(slot(i), Items.PLAYER_HEAD, "§b" + name, () -> {
                if (!stillAdmin(p)) return;
                adminPlayer(p, id, name);
            }, "§7" + id,
                    "§7领地 §f" + count + " / " + claims.limits.get(id, Limits.Field.COUNT, settings),
                    "§7边长 §f" + claims.limits.get(id, Limits.Field.SIDE, settings)
                            + "  §7体积 §f" + claims.limits.get(id, Limits.Field.VOLUME, settings));
        }
        footer(page, n, list.size(), v -> admin(p, v));
        display(page);
    }

    private void adminPlayer(ServerPlayerEntity p, UUID id, String name) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        state.target = id;
        state.targetName = name;
        Page page = new Page(p, true);
        page.back(() -> admin(p, state.listPage));
        page.put(4, Items.PLAYER_HEAD, "玩家领地管理", null, name, "§7" + id);
        putLimitButton(page, p, 19, Limits.Field.COUNT, Items.CHEST);
        putLimitButton(page, p, 21, Limits.Field.SIDE, Items.MAP);
        putLimitButton(page, p, 23, Limits.Field.VOLUME, Items.BOOK);
        page.put(29, Items.GRASS_BLOCK, "查看领地", () -> {
            if (!stillAdmin(p)) return;
            adminClaims(p, 0);
        }, "§7查看该玩家的领地");
        page.put(33, Items.BARRIER, "恢复默认上限", () -> {
            if (!stillAdmin(p)) return;
            confirmResetAll(p);
        }, "§7三项上限全部恢复为全局默认", "§7需确认");
        display(page);
    }

    private void putLimitButton(Page page, ServerPlayerEntity p, int slot, Limits.Field field, Item icon) {
        UUID id = adminState(p).target;
        int effective = claims.limits.get(id, field, settings);
        page.put(slot, icon, field.title, () -> {
            if (!stillAdmin(p)) return;
            openKeypad(p, field);
        }, limitText(field, effective),
                "§7全局默认 " + field.defaultValue(settings),
                claims.limits.custom(id, field) ? "§e已自定义" : "§7使用全局默认");
    }

    private void openKeypad(ServerPlayerEntity p, Limits.Field field) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        state.field = field;
        state.digits = "";
        keypad(p);
    }

    private void keypad(ServerPlayerEntity p) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        if (state.target == null || state.field == null) { admin(p, state.listPage); return; }
        Limits.Field field = state.field;
        Page page = new Page(p, true);
        page.back(() -> adminPlayer(p, state.target, state.targetName));
        page.put(4, Items.PAPER, "输入上限", null,
                state.targetName + " " + field.title,
                "输入 " + (state.digits.isEmpty() ? "_" : state.digits),
                "§7允许范围 " + field.min + " .. " + field.max);
        int[] slots = {40, 12, 13, 14, 21, 22, 23, 30, 31, 32};
        for (int d = 0; d <= 9; d++) {
            int digit = d;
            page.put(slots[d], digit==0 ? Items.SNOWBALL : Items.PAPER, "§f" + digit, () -> {
                if (!stillAdmin(p)) return;
                appendDigit(p, digit);
            });
        }
        page.put(39, Items.ARROW, "§e退格", () -> {
            if (!stillAdmin(p)) return;
            if (!state.digits.isEmpty()) state.digits = state.digits.substring(0, state.digits.length() - 1);
            keypad(p);
        });
        page.put(41, Items.REDSTONE, "§c清空", () -> {
            if (!stillAdmin(p)) return;
            state.digits = "";
            keypad(p);
        });
        page.put(47, Items.BARRIER, "§e重置此项", () -> {
            if (!stillAdmin(p)) return;
            confirmResetField(p);
        }, "§7仅恢复 " + field.title, "§7需确认");
        page.put(51, Items.LIME_WOOL, "§a提交", () -> {
            if (!stillAdmin(p)) return;
            submitKeypad(p);
        }, "§7确认后才会保存");
        display(page);
    }

    private void appendDigit(ServerPlayerEntity p, int digit) {
        AdminState state = adminState(p);
        String next = state.digits.equals("0") ? String.valueOf(digit) : state.digits + digit;
        if (next.length() > 9) {
            tell(p, "§c输入过长。");
            keypad(p);
            return;
        }
        try {
            long value = Long.parseLong(next);
            if (value > Integer.MAX_VALUE) {
                tell(p, "§c数值超出范围。");
                keypad(p);
                return;
            }
        } catch (NumberFormatException ex) {
            tell(p, "§c数值无效。");
            keypad(p);
            return;
        }
        state.digits = next;
        keypad(p);
    }

    private Integer parseDigits(ServerPlayerEntity p, Limits.Field field, String digits) {
        if (digits == null || digits.isEmpty()) {
            tell(p, "§c请先输入数字。");
            return null;
        }
        try {
            long raw = Long.parseLong(digits);
            if (raw < Integer.MIN_VALUE || raw > Integer.MAX_VALUE) {
                tell(p, "§c数值超出范围。");
                return null;
            }
            int value = (int) raw;
            if (!field.valid(value)) {
                tell(p, "§c" + field.title + " 允许范围 " + field.min + " .. " + field.max + "。");
                return null;
            }
            return value;
        } catch (NumberFormatException ex) {
            tell(p, "§c数值无效。");
            return null;
        }
    }

    private void submitKeypad(ServerPlayerEntity p) {
        AdminState state = adminState(p);
        Integer value = parseDigits(p, state.field, state.digits);
        if (value == null) { keypad(p); return; }
        confirmLimit(p, state.field, value, false);
    }

    private void confirmResetField(ServerPlayerEntity p) {
        confirmLimit(p, adminState(p).field, null, false);
    }

    private void confirmResetAll(ServerPlayerEntity p) {
        confirmLimit(p, null, null, true);
    }

    private void confirmLimit(ServerPlayerEntity p, Limits.Field field, Integer value, boolean all) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        UUID id = state.target;
        String name = state.targetName;
        long revision = claims.limits.revision(id);
        Page page = new Page(p, true);
        page.back(all ? () -> adminPlayer(p, id, name) : () -> keypad(p));
        String title = all ? "确认恢复默认上限" : value == null ? "确认重置此项" : "确认修改上限";
        List<String> summary = new ArrayList<>();
        summary.add("§7玩家 " + name);
        summary.add("§7" + id);
        for (Limits.Field key : Limits.Field.values()) {
            if (!all && key != field) continue;
            int before = claims.limits.get(id, key, settings);
            int after = value == null ? key.defaultValue(settings) : value;
            summary.add("§7" + key.title + "  " + limitText(key, before) + " → " + limitText(key, after));
        }
        page.put(4, Items.NAME_TAG, title, null, summary.toArray(new String[0]));
        page.put(21, Items.ARROW, "§7取消", all ? () -> adminPlayer(p, id, name) : () -> keypad(p));
        page.put(23, Items.LIME_WOOL, "§a确认", () -> commitLimit(p, id, name, field, value, revision, all));
        display(page);
    }

    private void commitLimit(ServerPlayerEntity p, UUID id, String name, Limits.Field field, Integer value, long revision, boolean all) {
        if (!stillAdmin(p)) return;
        if (claims.limits.revision(id) != revision) {
            tell(p, "§e上限已变化，请重新确认。");
            adminPlayer(p, id, name);
            return;
        }
        try {
            boolean ok = all ? claims.limits.change(id, name, null, null, revision)
                    : claims.limits.change(id, name, field, value, revision);
            if (!ok) {
                tell(p, "§e保存被拒绝，上限未更改。");
                adminPlayer(p, id, name);
                return;
            }
            log.info("HoeLand admin " + p.getGameProfile().name() + " updated limits for " + name + " " + id
                    + (all ? " reset-all" : " " + field + "=" + value));
            tell(p, "§a已更新 " + name + " 的领地上限，下次圈地生效。");
            adminPlayer(p, id, name);
        } catch (IOException ex) {
            log.log(Level.SEVERE, "写入玩家上限失败 " + id, ex);
            tell(p, "§c保存失败，原上限不变。");
            adminPlayer(p, id, name);
        }
    }

    private void adminClaims(ServerPlayerEntity p, int requested) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        UUID id = state.target;
        if (id == null) { admin(p, state.listPage); return; }
        List<Claim> list = new ArrayList<>(claims.owned(id));
        list.sort(Comparator.comparing(c -> c.id));
        int n = pageNumber(requested, list.size(), PER_PAGE);
        state.claimsPage = n;
        Page page = new Page(p, true);
        page.back(() -> adminPlayer(p, id, state.targetName));
        page.put(4, Items.GRASS_BLOCK, "玩家领地列表", null, "§7" + state.targetName, "§7" + id, "§7共 " + list.size() + " 块");
        if (list.isEmpty()) page.put(22, Items.PAPER, "§7该玩家没有领地", null);
        for (int i = 0; i < PER_PAGE && n * PER_PAGE + i < list.size(); i++) {
            Claim c = list.get(n * PER_PAGE + i);
            page.put(slot(i), Items.MAP, "§a" + c.shown(), () -> {
                if (!stillAdmin(p)) return;
                adminDetail(p, c);
            }, "§7世界 §f" + c.worldName, "§7" + c.box.range(), "§7编号 §f#" + c.id);
        }
        footer(page, n, list.size(), v -> adminClaims(p, v));
        display(page);
    }

    private void adminDetail(ServerPlayerEntity p, Claim c) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        if (c == null || claims.get(c.id) != c || state.target == null || !c.owner.equals(state.target)) {
            tell(p, "§e领地已不存在或领主已变化。");
            adminClaims(p, state.claimsPage);
            return;
        }
        Page page = new Page(p, true);
        page.back(() -> adminClaims(p, state.claimsPage));
        page.put(4, Items.WRITABLE_BOOK, "管理领地", null, "§7" + state.targetName, "§7" + c.shown());
        page.put(13, Items.BOOK, "§b" + c.label(), null,
                c.worldName,
                "§7领主 §f" + c.ownerName,
                "§7大小 §f" + c.box.size(),
                "§7" + c.box.range(),
                "§7编号 §f#" + c.id);
        page.put(29, Items.SPYGLASS, "§b显示边界", () -> {
            if (!stillAdmin(p)) return;
            if (claims.get(c.id) != c || !c.owner.equals(state.target)) {
                tell(p, "§e领地已不存在或领主已变化。");
                adminClaims(p, state.claimsPage);
                return;
            }
            selector.showClaim(p, c, true);
        }, "§7关闭菜单并显示粒子边界");
        page.put(33, Items.TNT, "§c删除领地", () -> {
            if (!stillAdmin(p)) return;
            confirmAdminDelete(p, c);
        }, "§7需确认，解除保护后方块保留");
        display(page);
    }

    private void confirmAdminDelete(ServerPlayerEntity p, Claim c) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        if (c == null || claims.get(c.id) != c || !c.owner.equals(state.target)) {
            tell(p, "§e领地已不存在或领主已变化。");
            adminClaims(p, state.claimsPage);
            return;
        }
        Page page = new Page(p, true);
        page.back(() -> adminDetail(p, c));
        page.put(4, Items.TNT, "确认删除领地", null,
                "§7玩家 " + state.targetName,
                "§7" + c.shown(),
                "§7世界 " + c.worldName,
                "§7" + c.box.range(), "§e仅解除保护，保留建筑");
        page.put(21, Items.LIME_WOOL, "§a取消", () -> adminDetail(p, c));
        page.put(23, Items.RED_WOOL, "§c确认删除领地", () -> commitAdminDelete(p, c));
        display(page);
    }

    private void commitAdminDelete(ServerPlayerEntity p, Claim c) {
        if (!stillAdmin(p)) return;
        AdminState state = adminState(p);
        if (c == null || claims.get(c.id) != c || state.target == null || !c.owner.equals(state.target)) {
            tell(p, "§e领地已不存在或领主已变化。");
            adminClaims(p, state.claimsPage);
            return;
        }
        String shown = c.shown();
        if (selector.delete(p, c)) {
            log.info("HoeLand admin " + p.getGameProfile().name() + " deleted claim " + shown
                    + " owner=" + state.targetName + " " + state.target);
        }
        adminClaims(p, state.claimsPage);
    }
}
