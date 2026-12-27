package dev.hoeland;

import dev.hoeland.Claims.Claim;
import dev.hoeland.Claims.Member;
import java.io.IOException;
import java.util.*;
import java.util.function.*;
import java.util.logging.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.conversations.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import static dev.hoeland.Selector.tell;

/** Inventory actions are bound to a particular viewer and snapshot, never to titles or item names. */
class Menu implements Listener {
    static final String TITLE = "HoeLand · /home";
    private static final int PER_PAGE = 28;
    private static final int OWNED_PAGE = 5;
    private static final int[] OWNED_SLOTS = {0, 9, 18, 27, 36};
    private static final int[] RENAME_SLOTS = {1, 10, 19, 28, 37};
    private static final int[] DELETE_SLOTS = {2, 11, 20, 30, 38};
    private final Claims claims;
    private final Settings cfg;
    private final boolean protection;
    private final Logger log;
    private final Consumer<Runnable> nextTick;
    private final Map<UUID, Page> open = new HashMap<>();
    private final Map<UUID, View> views = new HashMap<>();
    private final Map<UUID, Rename> renaming = new HashMap<>();
    private Selector selector;
    private Plugin plugin;
    private int renameSeq;
    private volatile boolean stopping;

    Menu(Claims claims, Settings settings, Logger log, Consumer<Runnable> nextTick) {
        this.claims = claims;
        this.cfg = settings;
        this.protection = settings.protection;
        this.log = log;
        this.nextTick = nextTick;
    }

    void bind(Selector selector) { this.selector = selector; }

    void attach(Plugin plugin) { this.plugin = plugin; }

    private ConversationFactory conversations() {
        return new ConversationFactory(plugin)
                .withModality(false)
                .withLocalEcho(false)
                .withTimeout(60)
                .withEscapeSequence("取消")
                .withPrefix(new ConversationPrefix() {
                    @Override public String getPrefix(ConversationContext context) { return ""; }
                });
    }

    static final class Rename {
        final Claim claim;
        final boolean fromAll;
        final int token;
        Conversation conversation;
        Rename(Claim claim, boolean fromAll, int token) {
            this.claim = claim;
            this.fromAll = fromAll;
            this.token = token;
        }
    }

    static final class Popup {
        final Claim claim;
        final boolean fromAll;
        final int token;
        boolean used;
        Popup(Claim claim, boolean fromAll, int token) {
            this.claim = claim;
            this.fromAll = fromAll;
            this.token = token;
        }
    }

    static final class View {
        int ownedPage;
        int allPage;
        String selected;
        boolean settingsFromMembers, directGuests;
        int adminPage, adminClaimPage;
        UUID adminTarget;
        String adminName, adminDigits = "";
        Limits.Field adminField;
        long adminRevision;
        Integer adminPending;
        boolean adminResetField, adminResetAll;
    }

    static final class Button {
        final Material type;
        final String title;
        final String[] lore;
        final Runnable action;
        Button(Material type, String title, Runnable action, String[] lore) {
            this.type = type; this.title = title; this.action = action; this.lore = lore;
        }
        ItemStack icon() {
            ItemStack item = new ItemStack(type);
            if (type==Material.PAPER && title.matches("§f[2-9]")) item.setAmount(title.charAt(2)-'0');
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName(title);
            if (lore.length > 0) meta.setLore(Arrays.asList(lore));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
            return item;
        }
    }

    static final class Page implements InventoryHolder {
        final Player viewer;
        final Button[] buttons = new Button[54];
        final Claim[] renameClaim = new Claim[54];
        final boolean[] renameFromAll = new boolean[54];
        Popup popup;
        boolean busy;
        int generation;
        Inventory inventory;
        Page(Player viewer) { this.viewer = viewer; }
        void put(int slot, Material type, String name, Runnable action, String... lore) {
            buttons[slot] = new Button(type, name, action, lore);
        }
        void decorate() {
            for (int i = 0; i < 9; i++) {
                if (buttons[i] == null) put(i, Material.GRAY_STAINED_GLASS_PANE, " ", null);
                if (buttons[45 + i] == null) put(45 + i, Material.GRAY_STAINED_GLASS_PANE, " ", null);
            }
            put(53, Material.BARRIER, "§c关闭菜单", viewer::closeInventory);
        }
        void back(Runnable action) { put(45, Material.ARROW, "§b返回上一级", action); }
        @Override public Inventory getInventory() { return inventory; }
    }

    private View view(Player p) {
        return views.computeIfAbsent(p.getUniqueId(), id -> new View());
    }

    void remember(Page page) { open.put(page.viewer.getUniqueId(), page); }

    boolean viewing(Page page) {
        if (page == null || page.inventory == null) return false;
        // InventoryCloseEvent removes stale pages. Avoid calling InventoryView methods
        // directly: Bukkit changed it from an abstract class to an interface.
        return current(page);
    }

    Page begin(Player p, boolean chrome) {
        Page page = open.get(p.getUniqueId());
        if (page != null && page.viewer == p && viewing(page)) {
            page.generation++;
            page.busy = false;
            Arrays.fill(page.buttons, null);
            Arrays.fill(page.renameClaim, null);
            Arrays.fill(page.renameFromAll, false);
            page.popup = null;
        } else {
            page = new Page(p);
        }
        if (chrome) page.decorate();
        else page.put(53, Material.BARRIER, "§c关闭", p::closeInventory);
        return page;
    }

    void display(Page page) {
        boolean reuse = page.inventory != null && viewing(page);
        if (page.inventory == null) page.inventory = Bukkit.createInventory(page, 54, TITLE);
        for (int i = 0; i < 54; i++) {
            Button button = page.buttons[i];
            page.inventory.setItem(i, button == null ? null : button.icon());
        }
        if (!reuse) {
            if (page.viewer.openInventory(page.inventory) != null) remember(page);
        } else {
            remember(page);
            page.viewer.updateInventory();
        }
    }

    Collection<? extends Player> online() { return Bukkit.getOnlinePlayers(); }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof Page)) return;
        event.setCancelled(true);
        Page page = (Page) holder;
        if (event.getWhoClicked() != page.viewer || event.getClick() != ClickType.LEFT) return;
        dispatch(page, event.getRawSlot());
    }

    void dispatch(Page page, int slot) {
        if (page.busy || slot < 0 || slot >= page.buttons.length) return;
        Button button = page.buttons[slot];
        if (button == null || button.action == null) return;
        page.busy = true;
        final int generation = page.generation;
        // Inventory transitions must happen outside the inventory click transaction.
        nextTick.accept(() -> {
            page.busy = false;
            if (page.viewer.isOnline() && current(page) && page.generation == generation) button.action.run();
        });
    }

    boolean current(Page page) { return open.get(page.viewer.getUniqueId()) == page; }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void drag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Page) event.setCancelled(true);
    }

    @EventHandler public void close(InventoryCloseEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (holder instanceof Page) open.remove(event.getPlayer().getUniqueId(), holder);
    }

    @EventHandler public void quit(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        abandonRename(event.getPlayer(), false);
        open.remove(id);
        views.remove(id);
    }

    void shutdown() {
        stopping = true;
        for (Rename session : new ArrayList<>(renaming.values())) {
            if (session.conversation != null) session.conversation.abandon();
        }
        renaming.clear();
        views.clear();
        for (Page page : new ArrayList<>(open.values())) page.viewer.closeInventory();
        open.clear();
    }

    private void abandonRename(Player p, boolean notice) {
        Rename session = renaming.remove(p.getUniqueId());
        if (session == null) return;
        if (session.conversation != null) {
            session.conversation.abandon();
        }
        if (notice && p.isOnline()) tell(p, "已取消领地改名。");
    }

    private boolean owned(Player p, Claim c) {
        return c != null && c.owner.equals(p.getUniqueId()) && claims.get(c.id) == c;
    }

    private boolean valid(Player p, Claim c) {
        if (owned(p, c)) return true;
        tell(p, "§c只能管理自己仍持有的领地。");
        home(p);
        return false;
    }

    private boolean save(Player p, Claim c, Member old, Member replacement) {
        if (!owned(p, c)) {
            tell(p, "§c只能管理自己仍持有的领地。");
            home(p);
            return false;
        }
        try {
            if (claims.edit(p.getUniqueId(), c, old, replacement)) return true;
            tell(p, "§e领地或成员已变更，请重新选择。");
        } catch (IOException ex) {
            log.log(Level.SEVERE, "写入领地权限失败 #" + c.id, ex);
            tell(p, "§c保存失败，原权限不变。请联系管理员。");
        }
        home(p);
        return false;
    }

    private static int slot(int index) { return 10 + (index / 7) * 9 + index % 7; }
    private static int pageNumber(int requested, int count, int per) {
        if (count <= 0) return 0;
        return Math.max(0, Math.min(requested, (count - 1) / per));
    }
    private void footer(Page page, int number, int count, IntConsumer go) {
        int last = count <= 0 ? 0 : (count - 1) / PER_PAGE;
        if (number > 0) page.put(47, Material.ARROW, "§b上一页", () -> go.accept(number - 1));
        if (number < last) page.put(51, Material.ARROW, "§b下一页", () -> go.accept(number + 1));
        page.put(49, Material.PAPER, "§f第 " + (number + 1) + " / " + (last + 1) + " 页", null, "§7共 " + count + " 项");
        if (!protection) page.put(0, Material.REDSTONE_BLOCK, "§c领地保护已关闭", null, "§7权限会保存，开启保护后生效");
    }

    private List<Claim> ownedList(Player p) {
        List<Claim> list = new ArrayList<>(claims.owned(p.getUniqueId()));
        list.sort(Comparator.comparing(c -> c.id));
        return list;
    }

    private Claim selected(Player p, List<Claim> list) {
        View v = view(p);
        if (v.selected != null) {
            Claim c = claims.get(v.selected);
            if (owned(p, c) && list.indexOf(c) / OWNED_PAGE == v.ownedPage) return c;
        }
        if (list.isEmpty()) { v.selected = null; return null; }
        int n = pageNumber(v.ownedPage, list.size(), OWNED_PAGE);
        Claim c = list.get(n * OWNED_PAGE);
        v.selected = c.id;
        return c;
    }

    private String homeStatus(Claim c) {
        return c.hasHome() ? "§a已设置落点 §f(" + c.homeX + ", " + c.homeY + ", " + c.homeZ + ")"
                : "§e未设置落点，传送时在领地内寻找安全位置";
    }

    void home(Player p) { home(p, view(p).ownedPage); }

    void home(Player p, int requested) {
        abandonRename(p, false);
        List<Claim> list = ownedList(p);
        View v = view(p);
        v.ownedPage = pageNumber(requested, list.size(), OWNED_PAGE);
        Claim chosen = selected(p, list);
        Page page = begin(p, false);
        page.put(4, Material.GRASS_BLOCK, "§b我的领地", null,
                "§7" + list.size() + " / " + claims.limits.get(p.getUniqueId(), Limits.Field.COUNT, cfg),
                "§7最大边长 " + claims.limits.get(p.getUniqueId(), Limits.Field.SIDE, cfg)
                        + "  最大体积 " + claims.limits.get(p.getUniqueId(), Limits.Field.VOLUME, cfg),
                protection ? "§7选择左侧领地后使用右侧操作" : "§c领地保护已关闭，设置会保存但暂不生效");
        int start = v.ownedPage * OWNED_PAGE;
        for (int i = 0; i < OWNED_PAGE && start + i < list.size(); i++) {
            Claim c = list.get(start + i);
            boolean on = chosen != null && chosen.id.equals(c.id);
            page.put(OWNED_SLOTS[i], on ? Material.LIME_WOOL : Material.GRASS_BLOCK, "§a" + c.label(),
                    () -> { view(p).selected = c.id; home(p); },
                    "§7" + c.worldName, "§7" + c.box.size(), "§7" + c.box.range(), "§7#" + c.id);
            page.put(RENAME_SLOTS[i], Material.NAME_TAG, "§e领地改名", () -> renameRow(p, c),
                    "§7" + c.shown(), "§7在聊天中输入新名称");
            bindRename(page, RENAME_SLOTS[i], c, false);
            page.put(DELETE_SLOTS[i], Material.BARRIER, "§c删除领地", () -> deleteRow(p, c),
                    "§7" + c.shown(), "§7需确认，解除后原方块保留");
        }
        if (v.ownedPage > 0) page.put(45, Material.ARROW, "§b上一页", () -> home(p, v.ownedPage - 1));
        if (start + OWNED_PAGE < list.size()) page.put(46, Material.ARROW, "§b下一页", () -> home(p, v.ownedPage + 1));
        if (chosen != null) {
            page.put(13, Material.BOOK, "§b" + chosen.label(), null,
                    chosen.worldName, "§7" + chosen.box.size(), "§7" + chosen.box.range(),
                    "§7信任玩家 §b" + chosen.members().size(), homeStatus(chosen), "§7#" + chosen.id);
            page.put(21, Material.ENDER_PEARL, "§a回到领地", () -> confirmTeleport(p, chosen));
            page.put(24, Material.RED_BED, "§e设置落点", () -> setHome(p, chosen));
            page.put(29, Material.MAP, "§b显示边界", () -> showBorder(p, chosen), "§7关闭菜单并显示粒子边界");
            page.put(31, Material.PLAYER_HEAD, "§b信任玩家", () -> members(p, chosen, v.ownedPage, 0));
            page.put(33, Material.COMPARATOR, "§e领地规则", () -> {
                view(p).settingsFromMembers = false;
                settings(p, chosen, v.ownedPage, 0, false);
            });
            page.put(35, Material.IRON_DOOR, "§e访客权限", () -> {
                view(p).settingsFromMembers = false;
                view(p).directGuests = true;
                settings(p, chosen, v.ownedPage, 0, true);
            });
            if (chosen.renamed()) page.put(40, Material.PAPER, "§e恢复默认名", () -> confirmRestore(p, chosen, false),
                    "§7" + chosen.label(), "§7#" + chosen.id, "§7恢复为 领地 #" + chosen.id);
        } else {
            page.put(13, Material.WOODEN_HOE, "§e还没有领地", null,
                    "§7木锄左键起点，右键对角方块", "§7圈地后回到本页管理");
        }
        page.put(48, Material.COMPASS, "§b脚下领地", () -> underfoot(p));
        page.put(49, Material.WOODEN_HOE, "§e取消选点", () -> { selector.cancel(p); home(p); });
        page.put(50, Material.CLOCK, "§6撤销圈地", () -> confirmUndo(p));
        page.put(51, Material.BOOK, "§b圈地帮助", () -> help(p));
        if (p.hasPermission("hoeland.admin")) page.put(52, Material.CHEST, "§b全部领地", () -> all(p, 0));
        else page.put(52, Material.COMPASS, "§b编号查询", () -> lookup(p,""), "§7按八位领地编号查看");
        display(page);
    }

    private void underfoot(Player p) {
        Claim c = selector.standing(p);
        if (c == null) {
            tell(p, "脚下没有领地。");
            home(p);
            return;
        }
        selector.showClaim(p, c);
        if (owned(p, c)) {
            view(p).selected = c.id;
            List<Claim> list = ownedList(p);
            int index = 0;
            for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(c.id)) index = i;
            view(p).ownedPage = index / OWNED_PAGE;
        }
        home(p);
    }

    private void showBorder(Player p, Claim c) {
        if (claims.get(c.id) != c) {
            tell(p, "领地已不存在。");
            home(p);
            return;
        }
        selector.showClaim(p, c, true);
    }

    private void help(Player p) {
        Page page = begin(p, true);
        page.back(() -> home(p));
        page.put(4, Material.BOOK, "§b圈地帮助", null, "§7木锄圈地与菜单操作");
        page.put(13, Material.WOODEN_HOE, "§e如何圈地", null,
                "§7主手木锄，不潜行", "§7左键起点，右键对角方块即保存", "§7潜行可正常耕地");
        page.put(21, Material.COMPASS, "§e菜单说明", null,
                "§7/home 打开本菜单", "§7左侧选择自己的领地", "§7右侧管理传送、权限和规则");
        page.put(23, Material.CLOCK, "§e撤销与删除", null,
                "§7圈地后 60 秒内可撤销", "§7删除需在详情中确认", "§7解除保护后原方块保留");
        display(page);
    }

    private void lookup(Player p, String id) {
        Page page = begin(p, true);
        page.back(() -> home(p));
        page.put(4, Material.CHEST, "§b按编号查询", null, "§7领地编号  §f#" + id + "________".substring(id.length()), "§7依次选择 8 位编号");
        for (int i=0;i<16;i++) {
            String digit=Integer.toHexString(i);
            page.put(slot(i), Material.PAPER, "§f"+digit, () -> {
                if (id.length()<8) lookup(p,id+digit);
            });
        }
        page.put(47, Material.ARROW, "§e退一位", () -> lookup(p,id.isEmpty() ? "" : id.substring(0,id.length()-1)));
        page.put(49, Material.REDSTONE, "§c清空", () -> lookup(p,""));
        if (id.length()==8) page.put(51, Material.COMPASS, "§a查询 #" + id, () -> {
            Claim c = claims.get(id);
            if (c==null) { tell(p,"未找到领地 #" + id); lookup(p,""); }
            else details(p,c,false);
        });
        display(page);
    }

    private void all(Player p, int requested) {
        if (!p.hasPermission("hoeland.admin")) { lookup(p,""); return; }
        List<Claim> list = claims.all();
        View v = view(p);
        v.allPage = pageNumber(requested, list.size(), PER_PAGE);
        Page page = begin(p, true);
        page.back(() -> home(p));
        page.put(4, Material.CHEST, "§b全部领地", null, "§7按编号查看，含他人领地", "§7共 " + list.size() + " 块");
        if (list.isEmpty()) page.put(22, Material.PAPER, "§7目前没有任何领地", null);
        for (int i = 0; i < PER_PAGE && v.allPage * PER_PAGE + i < list.size(); i++) {
            Claim c = list.get(v.allPage * PER_PAGE + i);
            page.put(slot(i), Material.GRASS_BLOCK, "§a" + c.shown(), () -> inspect(p, c),
                    "§7" + c.ownerName, "§7" + c.worldName, "§7" + c.box.size(), "§7" + c.box.range(), "§7#" + c.id);
        }
        footer(page, v.allPage, list.size(), n -> all(p, n));
        display(page);
    }

    private void inspect(Player p, Claim c) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "领地已不存在。");
            all(p, view(p).allPage);
            return;
        }
        selector.showClaim(p, c);
        details(p, c, true);
    }

    private void details(Player p, Claim c, boolean fromAll) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "领地已不存在。");
            if (fromAll) all(p, view(p).allPage); else home(p);
            return;
        }
        if (owned(p, c) && !fromAll) {
            view(p).selected = c.id;
            home(p, ownedList(p).indexOf(c) / OWNED_PAGE);
            return;
        }
        boolean owner = owned(p, c);
        boolean admin = p.hasPermission("hoeland.admin");
        Page page = begin(p, true);
        page.back(fromAll ? () -> all(p, view(p).allPage) : () -> home(p));
        page.put(4, Material.WRITABLE_BOOK, "§b领地详情", null, "§7" + c.shown(), "§7#" + c.id, "§7" + c.ownerName);
        page.put(13, Material.BOOK, "§b" + c.label(), null,
                c.worldName, "§7" + c.box.size(), "§7" + c.box.range(),
                "§7领主 §f" + c.ownerName, "§7信任玩家 §b" + c.members().size(),
                owner ? homeStatus(c) : "§7仅领主可管理此领地", "§7#" + c.id);
        page.put(21, Material.MAP, "§b显示边界", () -> showBorder(p, c), "§7关闭菜单并显示粒子边界");
        if (owner) {
            page.put(23, Material.ENDER_PEARL, "§a回到领地", () -> confirmTeleport(p, c));
            page.put(31, Material.PLAYER_HEAD, "§b信任玩家", () -> members(p, c, view(p).ownedPage, 0));
            page.put(33, Material.NAME_TAG, "§e领地改名", () -> startRename(p, c, fromAll),
                    "§7在聊天中输入新名称", "§7输入 取消 可放弃");
            bindRename(page, 33, c, fromAll);
            if (c.renamed()) page.put(35, Material.PAPER, "§e恢复默认名", () -> confirmRestore(p, c, fromAll),
                    "§7恢复为 领地 #" + c.id);
        }
        if (owner || admin) {
            page.put(40, Material.REDSTONE_BLOCK, "§c删除领地", () -> confirmDelete(p, c, fromAll),
                    "§7需确认，解除后原方块保留");
        }
        display(page);
    }

    private void confirmDelete(Player p, Claim c, boolean fromAll) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "领地已不存在。");
            home(p);
            return;
        }
        if (!owned(p, c) && !p.hasPermission("hoeland.admin")) {
            tell(p, "§c你无权删除这块领地。");
            details(p, c, fromAll);
            return;
        }
        Page page = begin(p, true);
        page.back(() -> details(p, c, fromAll));
        page.put(4, Material.REDSTONE_BLOCK, "§c确认删除", null,
                "§7" + c.label(), "§7#" + c.id, "§7" + c.worldName, "§7" + c.box.range(),
                "§c解除保护，原方块保留");
        page.put(21, Material.LIME_WOOL, "§a取消删除", () -> details(p, c, fromAll));
        page.put(23, Material.RED_WOOL, "§c确认删除 " + c.shown(), () -> {
            Claim live = claims.get(c.id);
            if (live != c) {
                tell(p, "领地已不存在。");
                home(p);
                return;
            }
            if (!owned(p, live) && !p.hasPermission("hoeland.admin")) {
                tell(p, "§c你无权删除这块领地。");
                home(p);
                return;
            }
            if (selector.deleteClaim(p, live)) {
                if (c.id.equals(view(p).selected)) view(p).selected = null;
                home(p);
            } else details(p, live, fromAll);
        });
        display(page);
    }

    private void confirmUndo(Player p) {
        String id = selector.recentUndo(p);
        if (id == null) {
            tell(p, "没有可撤销的领地。");
            home(p);
            return;
        }
        Claim recent = claims.get(id);
        Page page = begin(p, true);
        page.back(() -> home(p));
        page.put(4, Material.CLOCK, "§6确认撤销", null, "§7将解除" + recent.shown(), "§7#" + id, "§7须在 60 秒内确认");
        page.put(13, Material.BOOK, "§b" + recent.label(), null,
                recent.worldName, "§7" + recent.box.size(), "§7" + recent.box.range(), "§7#" + id);
        page.put(21, Material.LIME_WOOL, "§a取消撤销", () -> home(p));
        page.put(23, Material.RED_WOOL, "§c确认撤销 " + recent.shown(), () -> {
            if (selector.undo(p, id)) home(p);
            else home(p);
        });
        display(page);
    }

    private void confirmTeleport(Player p, Claim c) {
        if (!valid(p, c)) return;
        Page page = begin(p, true);
        page.back(() -> home(p));
        page.put(4, Material.ENDER_PEARL, "§b确认传送", null, "§7仅传送到自己的" + c.shown(), "§7#" + c.id);
        page.put(13, Material.BOOK, "§b" + c.label(), null, c.worldName, "§7" + c.box.range(), homeStatus(c), "§7#" + c.id);
        page.put(21, Material.LIME_WOOL, "§a取消传送", () -> home(p));
        page.put(23, Material.ENDER_PEARL, "§a确认回到 " + c.shown(), () -> teleport(p, c));
        display(page);
    }

    private void teleport(Player p, Claim c) {
        if (!p.isOnline()) return;
        if (!owned(p, c)) {
            tell(p, "§c只能传送到自己仍持有的领地。");
            home(p);
            return;
        }
        World world = Bukkit.getWorld(c.box.world);
        if (world == null) {
            tell(p, "§c目标世界未加载，无法传送。");
            home(p);
            return;
        }
        Location dest = Landing.find(world, claims.get(c.id));
        if (dest == null) {
            tell(p, "§c领地内没有安全落点，请先设置落点或整理地面。");
            home(p);
            return;
        }
        if (!owned(p,c) || !Landing.safe(world,c,dest.getBlockX(),dest.getBlockY(),dest.getBlockZ())) {
            tell(p,"§c领地或落点已变更，已取消传送。");
            home(p);
            return;
        }
        Location now = p.getLocation();
        dest.setYaw(now.getYaw());
        dest.setPitch(now.getPitch());
        p.closeInventory();
        if (!p.teleport(dest)) {
            tell(p, "§c传送失败，请稍后重试。");
            return;
        }
        p.setFallDistance(0f);
        p.setVelocity(new org.bukkit.util.Vector());
        tell(p, "§a已回到" + c.shown() + "。");
    }

    private void setHome(Player p, Claim c) {
        if (!valid(p, c)) return;
        Location loc = p.getLocation();
        if (!p.getWorld().getUID().equals(c.box.world)
                || !c.box.contains(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())) {
            tell(p, "§e请站在这块领地内再设置落点。");
            home(p);
            return;
        }
        if (!Landing.safe(p.getWorld(), c, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())) {
            tell(p,"§c落点需要安全地面，脚部与头部必须在领地内且无阻挡。");
            return;
        }
        try {
            if (claims.home(p.getUniqueId(), c, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())) {
                tell(p, "§a已将" + c.shown() + " 的落点设为 ("
                        + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ() + ")。");
                home(p);
                return;
            }
            tell(p, "§e领地已变更，请重新选择。");
        } catch (IOException ex) {
            log.log(Level.SEVERE, "写入领地落点失败 #" + c.id, ex);
            tell(p, "§c保存失败，原落点不变。请联系管理员。");
        }
        home(p);
    }

    private void bindRename(Page page, int slot, Claim claim, boolean fromAll) {
        page.renameClaim[slot] = claim;
        page.renameFromAll[slot] = fromAll;
    }

    void onRenamePayload(Player player, byte[] payload) {
        if (stopping || player == null || !player.isOnline() || payload == null || payload.length == 0) return;
        Page page = open.get(player.getUniqueId());
        if (page == null || page.viewer != player || !current(page) || page.busy) return;
        if (payload[0] == RenameWire.OPEN) openRenamePopup(player, page, payload);
        else if (payload[0] == RenameWire.SUBMIT) submitRenamePopup(player, page, payload);
    }

    private void openRenamePopup(Player p, Page page, byte[] payload) {
        Integer slot = RenameWire.openSlot(payload);
        if (slot == null || page.popup != null) return;
        Claim claim = page.renameClaim[slot];
        Button button = page.buttons[slot];
        if (claim == null || button == null || button.action == null || button.type != Material.NAME_TAG) return;
        if (!owned(p, claim)) {
            tell(p, "领地已不存在。");
            home(p);
            return;
        }
        boolean fromAll = page.renameFromAll[slot];
        view(p).selected = claim.id;
        Page next = begin(p, false);
        int token = ++renameSeq;
        next.popup = new Popup(claim, fromAll, token);
        renderPopup(next, null, null);
        display(next);
    }

    private void renderPopup(Page page, String error, String attempted) {
        Popup popup = page.popup;
        Claim claim = popup.claim;
        Arrays.fill(page.buttons, null);
        if (error == null) {
            page.put(4, Material.NAME_TAG, "输入领地名", null,
                    Integer.toString(popup.token), "#" + claim.id, claim.label(), claim.worldName);
        } else {
            page.put(4, Material.NAME_TAG, "输入领地名", null,
                    Integer.toString(popup.token), "#" + claim.id, claim.label(), claim.worldName,
                    error, attempted == null ? "" : attempted);
        }
        page.put(21, Material.LIME_WOOL, "§a取消改名", () -> {
            if (popup.fromAll) details(page.viewer, claim, true);
            else home(page.viewer);
        });
        page.put(53, Material.BARRIER, "§c关闭", page.viewer::closeInventory);
    }

    private void submitRenamePopup(Player p, Page page, byte[] payload) {
        Popup popup = page.popup;
        RenameWire.Submit submit = RenameWire.submit(payload);
        if (popup == null || popup.used || submit == null || submit.token != popup.token) return;
        Claim claim = popup.claim;
        if (!owned(p, claim)) {
            tell(p, "领地已不存在。");
            home(p);
            return;
        }
        String name = Claims.checkedName(submit.name);
        if (name == null) {
            renderPopup(page, "名称无效", "");
            display(page);
            return;
        }
        if (name.equals(claim.customName)) {
            renderPopup(page, "名称未改变", name);
            display(page);
            return;
        }
        if (claims.taken(p.getUniqueId(), claim, name)) {
            renderPopup(page, "你已有同名领地，请换一个名称。", name);
            display(page);
            return;
        }
        popup.used = true;
        confirmRename(p, claim, popup.fromAll, name);
    }

    private void renameRow(Player p, Claim c) {
        if (!valid(p, c)) return;
        view(p).selected = c.id;
        startRename(p, c, false);
    }

    private void deleteRow(Player p, Claim c) {
        if (!valid(p, c)) return;
        view(p).selected = c.id;
        confirmDelete(p, c, false);
    }

    private void startRename(Player p, Claim c, boolean fromAll) {
        if (!valid(p, c)) return;
        if (plugin == null) {
            tell(p, "§c当前无法输入新名称。");
            details(p, c, fromAll);
            return;
        }
        if (p.isConversing()) {
            tell(p, "§e请先结束当前对话，再改名。");
            details(p, c, fromAll);
            return;
        }
        abandonRename(p, false);
        final int token = ++renameSeq;
        Rename session = new Rename(c, fromAll, token);
        renaming.put(p.getUniqueId(), session);
        Conversation conversation = conversations()
                .withFirstPrompt(new StringPrompt() {
                    @Override public String getPromptText(ConversationContext context) {
                        return "§3[木锄圈地] §f请输入 " + c.shown() + " 的新名称，1–12 个字。请在 60 秒内发送，输入「取消」可放弃。";
                    }
                    @Override public Prompt acceptInput(ConversationContext context, String input) {
                        if (!stopping) nextTick.accept(() -> finishRenameInput(p, c, fromAll, token, input));
                        return Prompt.END_OF_CONVERSATION;
                    }
                })
                .addConversationAbandonedListener(event -> {
                    if (stopping || event.gracefulExit()) return;
                    nextTick.accept(() -> {
                        if (!renaming.remove(p.getUniqueId(), session) || !p.isOnline()) return;
                        // A timeout must not replace whatever screen the player opened meanwhile.
                        tell(p, "已取消领地改名。");
                    });
                })
                .buildConversation(p);
        session.conversation = conversation;
        p.closeInventory();
        conversation.begin();
    }

    private void finishRenameInput(Player p, Claim c, boolean fromAll, int token, String input) {
        Rename live = renaming.get(p.getUniqueId());
        if (live == null || live.token != token || !p.isOnline()) return;
        renaming.remove(p.getUniqueId());
        if (!owned(p, c)) {
            tell(p, "§c只能管理自己仍持有的领地。");
            home(p);
            return;
        }
        if (input != null && "取消".equals(input.trim())) {
            tell(p, "已取消领地改名。");
            details(p, c, fromAll);
            return;
        }
        String name = Claims.checkedName(input);
        if (name == null) {
            tell(p, "§c名称无效。请使用 1-12 个文字、数字、空格、_ 或 -，且不能使用 取消。");
            details(p, c, fromAll);
            return;
        }
        if (claims.taken(p.getUniqueId(), c, name)) {
            tell(p, "§c你已有同名领地，请换一个名称。");
            details(p, c, fromAll);
            return;
        }
        confirmRename(p, c, fromAll, name);
    }

    private void confirmRename(Player p, Claim c, boolean fromAll, String name) {
        if (!valid(p, c)) return;
        Page page = begin(p, true);
        page.back(() -> details(p, c, fromAll));
        page.put(4, Material.NAME_TAG, "§b确认改名", null,
                "§7旧名称 §f" + c.label(), "§7新名称 §f" + name, "§7#" + c.id, c.worldName);
        page.put(13, Material.BOOK, "§b" + name, null, "§7" + c.shown(), "§7#" + c.id);
        page.put(21, Material.LIME_WOOL, "§a取消改名", () -> details(p, c, fromAll));
        page.put(23, Material.NAME_TAG, "§a确认改名 " + name, () -> applyRename(p, c, fromAll, name));
        display(page);
    }

    private void confirmRestore(Player p, Claim c, boolean fromAll) {
        if (!valid(p, c)) return;
        if (!c.renamed()) {
            details(p, c, fromAll);
            return;
        }
        Page page = begin(p, true);
        page.back(() -> details(p, c, fromAll));
        page.put(4, Material.PAPER, "§b确认恢复默认名", null,
                "§7旧名称 §f" + c.label(), "§7新名称 §f领地 #" + c.id, "§7#" + c.id);
        page.put(21, Material.LIME_WOOL, "§a取消恢复", () -> details(p, c, fromAll));
        page.put(23, Material.PAPER, "§a确认恢复默认名", () -> applyRename(p, c, fromAll, ""));
        display(page);
    }

    private void applyRename(Player p, Claim c, boolean fromAll, String name) {
        if (!p.isOnline()) return;
        Claim live = claims.get(c.id);
        if (live != c || !owned(p, live)) {
            tell(p, "§c只能管理自己仍持有的领地。");
            home(p);
            return;
        }
        try {
            if (claims.rename(p.getUniqueId(), live, name)) {
                tell(p, name.isEmpty() ? "§a已恢复 " + live.shown() + " 的默认名。"
                        : "§a已将领地名称设为 " + live.shown() + "。");
                details(p, live, fromAll);
                return;
            }
            tell(p, "§e名称无效、已被使用，或领地已变更。");
        } catch (IOException ex) {
            log.log(Level.SEVERE, "写入领地名称失败 #" + c.id, ex);
            tell(p, "§c保存失败，原名称不变。请联系管理员。");
        }
        details(p, live, fromAll);
    }

    void members(Player p, Claim c, int parent, int requested) {
        if (!valid(p, c)) return;
        view(p).selected = c.id;
        List<Member> list = new ArrayList<>(c.members());
        list.sort(Comparator.comparing(m -> m.name, String.CASE_INSENSITIVE_ORDER));
        int n = pageNumber(requested, list.size(), PER_PAGE);
        Page page = begin(p, true);
        page.back(() -> home(p));
        page.put(4, Material.BOOK, "§b信任玩家", null, "§7" + c.worldName + " #" + c.id, "§7" + c.box.range(), "§7权限仅对这块领地生效");
        page.put(1, Material.COMPARATOR, "§e领地设置", () -> {
                    view(p).settingsFromMembers = true;
                    settings(p, c, parent, n, false);
                },
                "§7玩家对战、怪物生成、火焰、爆炸等", "§7陌生玩家权限与右键限制",
                c.rules().lockRightClick ? "§a陌生玩家右键已锁定" : "§6陌生玩家右键按单项设置");
        Runnable add = () -> pick(p, c, parent, n, 0);
        page.put(7, Material.EMERALD, "§a添加信任玩家", add, "§7从在线玩家中选择", "§7初始权限全部关闭");
        if (list.isEmpty()) page.put(22, Material.EMERALD, "§a添加第一位信任玩家", add, "§7选择在线玩家，再逐项授权");
        for (int i = 0; i < PER_PAGE && n * PER_PAGE + i < list.size(); i++) {
            Member m = list.get(n * PER_PAGE + i);
            page.put(slot(i), Material.PLAYER_HEAD, "§b" + m.name, () -> edit(p, c, parent, n, m),
                    "§7已开启 §f" + m.count() + " / " + Right.values().length, "§7玩家 ID §8" + m.id.toString().substring(0, 8), "", "§e点击设置权限或移除");
        }
        footer(page, n, list.size(), v -> members(p, c, parent, v));
        display(page);
    }

    private void pick(Player p, Claim c, int parent, int memberPage, int requested) {
        if (!valid(p, c)) return;
        List<Player> choices = new ArrayList<>();
        for (Player who : online()) {
            if (!who.getUniqueId().equals(c.owner) && c.member(who.getUniqueId()) == null && p.canSee(who)) choices.add(who);
        }
        choices.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        int n = pageNumber(requested, choices.size(), PER_PAGE);
        Page page = begin(p, true);
        page.back(() -> members(p, c, parent, memberPage));
        page.put(4, Material.COMPASS, "§b刷新在线列表", () -> pick(p, c, parent, memberPage, n), "§7已隐藏领主和已添加的玩家");
        if (choices.isEmpty()) page.put(22, Material.PAPER, "§7暂无可添加的在线玩家", null, "§7对方上线后点击指南针刷新");
        for (int i = 0; i < PER_PAGE && n * PER_PAGE + i < choices.size(); i++) {
            Player who = choices.get(n * PER_PAGE + i);
            page.put(slot(i), Material.PLAYER_HEAD, "§a" + who.getName(), () -> {
                if (!who.isOnline() || !p.canSee(who)) {
                    tell(p, "§e该玩家已不在在线列表。");
                    pick(p, c, parent, memberPage, n);
                    return;
                }
                if (!owned(p, c)) {
                    tell(p, "§c只能管理自己仍持有的领地。");
                    home(p);
                    return;
                }
                Member m = new Member(who.getUniqueId(), who.getName());
                if (save(p, c, null, m)) {
                    tell(p, "§a已添加 " + m.name + "，请按需开启权限。");
                    edit(p, c, parent, memberPage, m);
                }
            }, "§7玩家 ID §8" + who.getUniqueId().toString().substring(0, 8), "§e点击添加并设置权限");
        }
        footer(page, n, choices.size(), v -> pick(p, c, parent, memberPage, v));
        display(page);
    }

    private void edit(Player p, Claim c, int parent, int n, Member m) {
        if (!valid(p, c)) return;
        if (c.member(m.id) != m) { members(p, c, parent, n); return; }
        Page page = begin(p, true);
        page.back(() -> members(p, c, parent, n));
        page.put(4, Material.PLAYER_HEAD, "§b权限设置", null, "§b" + m.name + " §f· #" + c.id,
                "§7已开启 §f" + m.count() + " / " + Right.values().length,
                protection ? "§7点击图标或下方羊毛，自动保存" : "§c保护已关闭，保存后暂不生效");
        for (Right r : Right.values()) {
            boolean enabled = m.has(r);
            Runnable toggle = () -> {
                if (!owned(p, c) || c.member(m.id) != m) {
                    tell(p, "§e领地或成员已变更，请重新选择。");
                    home(p);
                    return;
                }
                Member next = m.toggle(r);
                if (save(p, c, m, next)) edit(p, c, parent, n, next);
            };
            switchButton(page, r.ordinal(), r.icon, r.title, r.detail, enabled, toggle);
        }
        page.put(49, Material.REDSTONE_BLOCK, "§c移除信任玩家", () -> confirm(p, c, parent, n, m), "§7需确认，移除后使用陌生玩家权限");
        display(page);
    }

    private void switchButton(Page page, int index, Material icon, String title, String detail, boolean enabled, Runnable toggle) {
        String status = enabled ? "§a已允许" : "§c已禁止";
        String hint = enabled ? "§e点击关闭" : "§e点击开启";
        page.put(19 + index, icon, "§f" + title + "  " + status, toggle, "§7" + detail, hint);
        page.put(28 + index, enabled ? Material.LIME_WOOL : Material.RED_WOOL, status + " §f· " + title, toggle, hint);
    }

    private void settings(Player p, Claim c, int parent, int n, boolean visitors) {
        if (!valid(p, c)) return;
        Rules before = c.rules();
        Page page = begin(p, true);
        Runnable environment = () -> settings(p, c, parent, n, false);
        Runnable publicRights = () -> { view(p).directGuests=false; settings(p, c, parent, n, true); };
        boolean fromMembers = view(p).settingsFromMembers;
        page.back(visitors ? (view(p).directGuests ? () -> home(p) : environment) : (fromMembers ? () -> members(p, c, parent, n) : () -> home(p)));
        page.put(4, Material.BOOK, visitors ? "§b访客权限" : "§b领地规则", null,
                "§7" + c.worldName + " #" + c.id,
                visitors ? "§7仅影响不在信任名单中的玩家" : "§7绿色允许，红色禁止。只影响此领地",
                protection ? "§7左键切换，自动保存" : "§c保护已关闭，设置暂不生效");
        Consumer<Rules> change = next -> {
            if (!owned(p, c)) {
                tell(p, "§c只能管理自己仍持有的领地。");
                home(p);
                return;
            }
            try {
                if (claims.configure(p.getUniqueId(), c, before, next)) {
                    settings(p, c, parent, n, visitors);
                    return;
                }
                tell(p, "§e领地或设置已变化，请重新选择。");
            } catch (IOException ex) {
                log.log(Level.SEVERE, "写入领地设置失败 #" + c.id, ex);
                tell(p, "§c写入失败，原设置不变。请联系管理员。");
            }
            home(p);
        };
        if (visitors) {
            for (Right r : Right.values()) {
                Runnable toggle = () -> change.accept(before.toggle(r));
                if (before.lockRightClick && before.allowsGuest(r) && r != Right.BREAK) {
                    String hint = r == Right.SWITCH ? "§7压力板仍可触发" : r == Right.USE ? "§7非右键交互仍可用" : "§7解除右键限制后生效";
                    page.put(19 + r.ordinal(), r.icon, "§f" + r.title + "  §6右键已锁定", toggle, "§7" + r.detail, hint, "§e点击取消授权");
                    page.put(28 + r.ordinal(), Material.ORANGE_WOOL, "§6已选 · 右键已锁定", toggle, hint, "§e点击取消授权");
                } else switchButton(page, r.ordinal(), r.icon, r.title, r.detail, before.allowsGuest(r), toggle);
            }
            page.put(49, Material.IRON_DOOR, before.lockRightClick ? "§c陌生玩家右键 · 已禁止" : "§a陌生玩家右键 · 按单项权限",
                    () -> change.accept(before.toggleLock()),
                    "§7主副手均受限，包括进食、拉弓", "§7优先于上方单项设置，不清空已选权限",
                    before.lockRightClick ? "§e点击解除限制" : "§e点击禁止所有右键");
            if (before.lockRightClick) page.put(13, Material.REDSTONE_TORCH, "§6右键已锁定", null,
                    "§7橙色为已选权限，右键操作暂不生效", "§7点击底部铁门解除限制");
        } else {
            for (Rules.Flag f : Rules.Flag.values()) {
                switchButton(page, f.ordinal(), f.icon, f.title, f.detail, before.enabled(f), () -> change.accept(before.toggle(f)));
            }
            page.put(49, Material.PLAYER_HEAD, "§e陌生玩家默认权限", publicRights,
                    "§7已选 " + before.guestCount() + " / " + Right.values().length + " 项",
                    before.lockRightClick ? "§a陌生玩家右键已锁定" : "§6右键按单项权限处理", "§e点击设置权限与右键限制");
        }
        display(page);
    }

    private void confirm(Player p, Claim c, int parent, int n, Member m) {
        if (!valid(p, c)) return;
        Page page = begin(p, true);
        page.back(() -> edit(p, c, parent, n, m));
        page.put(4, Material.PLAYER_HEAD, "§c确认移除", null, "§f" + m.name, "§7移除后将按本领地的陌生玩家权限处理");
        page.put(21, Material.LIME_WOOL, "§a取消，保留信任", () -> edit(p, c, parent, n, m));
        page.put(23, Material.RED_WOOL, "§c确认移除 " + m.name, () -> {
            if (c.member(m.id) != m) {
                tell(p, "§e领地或成员已变更，请重新选择。");
                home(p);
                return;
            }
            if (save(p, c, m, null)) {
                tell(p, "已从 " + c.shown() + " 移除 " + m.name + "。");
                members(p, c, parent, n);
            }
        });
        display(page);
    }

    private boolean staff(Player p) {
        if (p != null && p.isOnline() && p.hasPermission("hoeland.admin")) return true;
        if (p != null && p.isOnline()) {
            tell(p, "§c你没有管理员权限。");
            p.closeInventory();
        }
        return false;
    }

    void admin(Player p) { abandonRename(p, false); admin(p, view(p).adminPage); }

    void admin(Player p, int requested) {
        if (!staff(p)) return;
        List<AdminPerson> people = people();
        View v = view(p);
        v.adminPage = pageNumber(requested, people.size(), PER_PAGE);
        Page page = begin(p, true);
        page.back(p::closeInventory);
        page.put(4, Material.COMMAND_BLOCK, "§b领地管理后台", null, "§7选择玩家后管理上限与领地", "§7共 " + people.size() + " 人");
        if (people.isEmpty()) page.put(22, Material.PAPER, "§7目前没有可管理的玩家", null);
        for (int i = 0; i < PER_PAGE && v.adminPage * PER_PAGE + i < people.size(); i++) {
            AdminPerson who = people.get(v.adminPage * PER_PAGE + i);
            int count = claims.owned(who.id).size();
            page.put(slot(i), Material.PLAYER_HEAD, "§b" + who.name, () -> {
                if (!staff(p)) return;
                v.adminTarget = who.id;
                v.adminName = who.name;
                adminPlayer(p);
            }, "§7" + who.id, "§7领地 " + count + " / " + claims.limits.get(who.id, Limits.Field.COUNT, cfg),
                    "§7边长 " + claims.limits.get(who.id, Limits.Field.SIDE, cfg)
                            + "  体积 " + claims.limits.get(who.id, Limits.Field.VOLUME, cfg));
        }
        footer(page, v.adminPage, people.size(), n -> admin(p, n));
        display(page);
    }

    private static final class AdminPerson {
        final UUID id;
        final String name;
        AdminPerson(UUID id, String name) { this.id = id; this.name = name; }
    }

    private List<AdminPerson> people() {
        Map<UUID, String> names = new LinkedHashMap<>();
        for (Player online : online()) names.put(online.getUniqueId(), online.getName());
        for (Claim claim : claims.all()) if (!names.containsKey(claim.owner)) names.put(claim.owner, claim.ownerName);
        for (Map.Entry<UUID, String> entry : claims.limits.names().entrySet())
            if (!names.containsKey(entry.getKey())) names.put(entry.getKey(), entry.getValue());
        List<AdminPerson> list = new ArrayList<>();
        for (Map.Entry<UUID, String> entry : names.entrySet())
            list.add(new AdminPerson(entry.getKey(), entry.getValue() == null ? entry.getKey().toString() : entry.getValue()));
        list.sort(Comparator.comparing((AdminPerson who) -> who.name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(who -> who.id.toString()));
        return list;
    }

    private String adminName(Player p) {
        View v = view(p);
        return v.adminName == null ? String.valueOf(v.adminTarget) : v.adminName;
    }

    private void adminPlayer(Player p) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminTarget == null) { admin(p); return; }
        Page page = begin(p, true);
        page.back(() -> admin(p));
        page.put(4, Material.PLAYER_HEAD, "§b玩家领地管理", null, "§7" + adminName(p), "§7" + v.adminTarget);
        limitButton(page, p, 19, Limits.Field.COUNT, Material.CHEST);
        limitButton(page, p, 21, Limits.Field.SIDE, Material.IRON_PICKAXE);
        limitButton(page, p, 23, Limits.Field.VOLUME, Material.MAP);
        page.put(29, Material.BOOK, "§b查看领地", () -> adminClaims(p, 0));
        boolean custom = claims.limits.custom(v.adminTarget, Limits.Field.COUNT)
                || claims.limits.custom(v.adminTarget, Limits.Field.SIDE)
                || claims.limits.custom(v.adminTarget, Limits.Field.VOLUME);
        page.put(33, Material.BARRIER, "§e恢复默认上限", () -> {
            if (!staff(p)) return;
            if (!custom && !(claims.limits.custom(v.adminTarget, Limits.Field.COUNT)
                    || claims.limits.custom(v.adminTarget, Limits.Field.SIDE)
                    || claims.limits.custom(v.adminTarget, Limits.Field.VOLUME))) {
                tell(p, "该玩家已在使用默认上限。");
                adminPlayer(p);
                return;
            }
            v.adminResetAll = true;
            v.adminResetField = false;
            v.adminRevision = claims.limits.revision(v.adminTarget);
            confirmLimit(p);
        }, "§7清除该玩家的全部自定义上限");
        display(page);
    }

    private void limitButton(Page page, Player p, int slot, Limits.Field field, Material icon) {
        UUID id = view(p).adminTarget;
        page.put(slot, icon, "§e" + field.title, () -> openKeypad(p, field),
                String.valueOf(claims.limits.get(id, field, cfg)),
                "§7全局默认 " + field.defaultValue(cfg),
                claims.limits.custom(id, field) ? "§e已自定义" : "§7使用默认");
    }

    private void openKeypad(Player p, Limits.Field field) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminTarget == null) { admin(p); return; }
        v.adminField = field;
        v.adminDigits = "";
        v.adminPending = null;
        v.adminResetField = false;
        v.adminResetAll = false;
        v.adminRevision = claims.limits.revision(v.adminTarget);
        keypad(p);
    }

    private void keypad(Player p) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminTarget == null || v.adminField == null) { adminPlayer(p); return; }
        Page page = begin(p, true);
        page.back(() -> adminPlayer(p));
        String typed = v.adminDigits.isEmpty() ? "输入 _" : "输入 " + v.adminDigits;
        page.put(4, Material.PAPER, "§b输入上限", null,
                "§7" + adminName(p) + " · " + v.adminField.title,
                "§7" + typed,
                "§7允许范围 " + v.adminField.min + " - " + v.adminField.max);
        int[] digits = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        int[] slots = {12, 13, 14, 21, 22, 23, 30, 31, 32};
        for (int i = 0; i < digits.length; i++) {
            int digit = digits[i];
            page.put(slots[i], Material.PAPER, "§f" + digit, () -> appendDigit(p, digit));
        }
        page.put(40, Material.SNOWBALL, "§f0", () -> appendDigit(p, 0));
        page.put(39, Material.ARROW, "§e退格", () -> {
            if (!staff(p)) return;
            if (!v.adminDigits.isEmpty()) v.adminDigits = v.adminDigits.substring(0, v.adminDigits.length() - 1);
            keypad(p);
        });
        page.put(41, Material.REDSTONE, "§c清空", () -> {
            if (!staff(p)) return;
            v.adminDigits = "";
            keypad(p);
        });
        page.put(47, Material.GOLD_INGOT, "§e恢复此项默认", () -> {
            if (!staff(p)) return;
            v.adminResetField = true;
            v.adminResetAll = false;
            v.adminPending = null;
            v.adminRevision = claims.limits.revision(v.adminTarget);
            confirmLimit(p);
        });
        page.put(51, Material.EMERALD, "§a提交", () -> submitLimit(p));
        display(page);
    }

    private void appendDigit(Player p, int digit) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminField == null) { adminPlayer(p); return; }
        String next = v.adminDigits + digit;
        if (next.length() > 1 && next.charAt(0) == '0') next = String.valueOf(digit);
        if (next.length() > 9) { keypad(p); return; }
        try {
            long value = Long.parseLong(next);
            if (value > Integer.MAX_VALUE) { keypad(p); return; }
        } catch (NumberFormatException overflow) {
            keypad(p);
            return;
        }
        v.adminDigits = next;
        keypad(p);
    }

    private void submitLimit(Player p) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminField == null || v.adminDigits.isEmpty()) {
            tell(p, "§e请先输入数字。");
            keypad(p);
            return;
        }
        int value;
        try { value = Integer.parseInt(v.adminDigits); }
        catch (NumberFormatException overflow) {
            tell(p, "§c数值超出范围。");
            keypad(p);
            return;
        }
        if (!v.adminField.valid(value)) {
            tell(p, "§c请输入 " + v.adminField.min + " 到 " + v.adminField.max + " 之间的整数。");
            keypad(p);
            return;
        }
        v.adminPending = value;
        v.adminResetField = false;
        v.adminResetAll = false;
        v.adminRevision = claims.limits.revision(v.adminTarget);
        confirmLimit(p);
    }

    private void confirmLimit(Player p) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminTarget == null) { admin(p); return; }
        Page page = begin(p, true);
        page.back(() -> {
            if (v.adminResetAll) adminPlayer(p);
            else keypad(p);
        });
        String title = v.adminResetAll ? "确认恢复默认上限" : v.adminResetField ? "确认恢复此项默认" : "确认修改上限";
        page.put(4, Material.PAPER, title, null, confirmLore(p));
        page.put(21, Material.ARROW, "§7取消", () -> {
            if (!staff(p)) return;
            if (v.adminResetAll) adminPlayer(p); else keypad(p);
        });
        page.put(23, Material.LIME_WOOL, "§a确认", () -> commitLimit(p));
        display(page);
    }

    private String[] confirmLore(Player p) {
        View v = view(p);
        List<String> lore = new ArrayList<>();
        lore.add("§7玩家 §f" + adminName(p));
        lore.add("§7" + v.adminTarget);
        if (v.adminResetAll) {
            for (Limits.Field field : Limits.Field.values()) {
                lore.add("§7" + field.title + " §f" + claims.limits.get(v.adminTarget, field, cfg)
                        + " §7→ §f" + field.defaultValue(cfg));
            }
        } else if (v.adminResetField) {
            lore.add("§7" + v.adminField.title + " §f" + claims.limits.get(v.adminTarget, v.adminField, cfg)
                    + " §7→ §f" + v.adminField.defaultValue(cfg));
        } else {
            lore.add("§7" + v.adminField.title + " §f" + claims.limits.get(v.adminTarget, v.adminField, cfg)
                    + " §7→ §f" + v.adminPending);
        }
        return lore.toArray(new String[0]);
    }

    private void commitLimit(Player p) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminTarget == null) { admin(p); return; }
        if (claims.limits.revision(v.adminTarget) != v.adminRevision) {
            tell(p, "§e上限已被其他操作修改，请重新确认。");
            adminPlayer(p);
            return;
        }
        Limits.Field field = v.adminResetAll ? null : v.adminField;
        Integer value = (v.adminResetAll || v.adminResetField) ? null : v.adminPending;
        if (!v.adminResetAll && !v.adminResetField && (field == null || value == null || !field.valid(value))) {
            tell(p, "§c提交内容无效。");
            adminPlayer(p);
            return;
        }
        try {
            if (!claims.limits.change(v.adminTarget, adminName(p), field, value, v.adminRevision)) {
                tell(p, "§e上限未更改，请重新操作。");
                adminPlayer(p);
                return;
            }
            log.info("管理员 " + p.getName() + " 更新了 " + adminName(p) + " (" + v.adminTarget + ") 的上限"
                    + (field == null ? "（全部恢复默认）" : " " + field.title + "=" + (value == null ? "默认" : value)));
            tell(p, "§a已更新 " + adminName(p) + " 的上限，下次圈地生效。");
        } catch (IOException ex) {
            log.log(Level.SEVERE, "写入玩家上限失败 " + v.adminTarget, ex);
            tell(p, "§c保存失败，原上限不变。请联系管理员。");
        }
        adminPlayer(p);
    }

    private void adminClaims(Player p, int requested) {
        if (!staff(p)) return;
        View v = view(p);
        if (v.adminTarget == null) { admin(p); return; }
        List<Claim> list = new ArrayList<>(claims.owned(v.adminTarget));
        list.sort(Comparator.comparing(c -> c.id));
        v.adminClaimPage = pageNumber(requested, list.size(), PER_PAGE);
        Page page = begin(p, true);
        page.back(() -> adminPlayer(p));
        page.put(4, Material.CHEST, "§b玩家领地列表", null, "§7" + adminName(p), "§7共 " + list.size() + " 块");
        if (list.isEmpty()) page.put(22, Material.PAPER, "§7该玩家没有领地", null);
        for (int i = 0; i < PER_PAGE && v.adminClaimPage * PER_PAGE + i < list.size(); i++) {
            Claim c = list.get(v.adminClaimPage * PER_PAGE + i);
            page.put(slot(i), Material.GRASS_BLOCK, "§a" + c.shown(), () -> adminDetail(p, c),
                    "§7" + c.worldName, "§7" + c.box.range(), "§7#" + c.id);
        }
        footer(page, v.adminClaimPage, list.size(), n -> adminClaims(p, n));
        display(page);
    }

    private void adminDetail(Player p, Claim c) {
        if (!staff(p)) return;
        View v = view(p);
        if (c == null || claims.get(c.id) != c || v.adminTarget == null || !c.owner.equals(v.adminTarget)) {
            tell(p, "领地已不存在。");
            adminClaims(p, v.adminClaimPage);
            return;
        }
        Page page = begin(p, true);
        page.back(() -> adminClaims(p, v.adminClaimPage));
        page.put(4, Material.WRITABLE_BOOK, "§b管理领地", null, "§7" + c.shown(), "§7#" + c.id, "§7" + adminName(p));
        page.put(13, Material.BOOK, "§b" + c.label(), null,
                c.worldName, "§7" + c.box.size(), "§7" + c.box.range(),
                "§7领主 §f" + c.ownerName, "§7#" + c.id);
        page.put(29, Material.MAP, "§b显示边界", () -> {
            if (!staff(p)) return;
            Claim live = claims.get(c.id);
            if (live != c || !live.owner.equals(v.adminTarget)) {
                tell(p, "领地已不存在。");
                adminClaims(p, v.adminClaimPage);
                return;
            }
            selector.showClaim(p, live, true);
        }, "§7关闭菜单并显示粒子边界");
        page.put(33, Material.REDSTONE_BLOCK, "§c删除领地", () -> confirmAdminDelete(p, c),
                "§7需确认，解除后原方块保留");
        display(page);
    }

    private void confirmAdminDelete(Player p, Claim c) {
        if (!staff(p)) return;
        View v = view(p);
        if (c == null || claims.get(c.id) != c || v.adminTarget == null || !c.owner.equals(v.adminTarget)) {
            tell(p, "领地已不存在。");
            adminClaims(p, v.adminClaimPage);
            return;
        }
        Page page = begin(p, true);
        page.back(() -> adminDetail(p, c));
        page.put(4, Material.REDSTONE_BLOCK, "确认删除领地", null,
                "§7玩家 §f" + adminName(p), "§7" + c.shown(), "§7" + c.worldName, "§7" + c.box.range(), "§e仅解除保护，保留建筑");
        page.put(21, Material.LIME_WOOL, "§a取消删除", () -> adminDetail(p, c));
        page.put(23, Material.RED_WOOL, "§c确认删除 " + c.shown(), () -> {
            if (!staff(p)) return;
            Claim live = claims.get(c.id);
            if (live != c || v.adminTarget == null || !live.owner.equals(v.adminTarget)) {
                tell(p, "领地已不存在。");
                adminClaims(p, v.adminClaimPage);
                return;
            }
            if (selector.deleteClaim(p, live)) {
                log.info("管理员 " + p.getName() + " 删除了 " + live.ownerName + " 的" + live.shown());
                adminClaims(p, v.adminClaimPage);
            } else adminDetail(p, live);
        });
        display(page);
    }
}
