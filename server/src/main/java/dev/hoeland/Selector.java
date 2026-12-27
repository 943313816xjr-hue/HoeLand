package dev.hoeland;

import dev.hoeland.Claims.Claim;
import dev.hoeland.Outline.Style;
import java.io.IOException;
import java.util.*;
import java.util.logging.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;

final class Selector implements Listener, TabExecutor {
    private static final class Session {
        Box first, display;
        Style style;
        long selectedUntil, visibleUntil, undoUntil;
        String undo;
        int frame;
    }
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Settings cfg;
    private final Claims claims;
    private final Logger logger;
    private final Outline outline;
    private final Menu menu;

    Selector(Claims claims, Settings cfg, Logger logger, Menu menu) {
        this.menu = menu;
        this.claims = claims;
        this.cfg = cfg;
        this.logger = logger;
        outline = cfg.particles ? new Outline() : null;
    }

    static void tell(Player p, String s) { p.sendMessage("§3[木锄圈地] §f" + s); }

    private Session session(Player p) {
        return sessions.computeIfAbsent(p.getUniqueId(), u -> new Session());
    }

    void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Session>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID,Session> entry = it.next();
            Session s = entry.getValue();
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p == null) { it.remove(); continue; }
            if (s.undoUntil <= now) s.undo = null;
            if (s.first != null && s.selectedUntil <= now) {
                s.first = null;
                if (s.style != Style.SAVED) s.display = null;
                tell(p, "选点已超时，请重新左键选点。");
            }
            if (s.display != null) {
                if (s.visibleUntil <= now || !s.display.world.equals(p.getWorld().getUID())) s.display = null;
                else outline.draw(p, s.display, s.style, cfg.budget, s.frame++);
            }
            if (s.first == null && s.display == null && s.undo == null) it.remove();
        }
    }

    void show(Player p, Box b, Style style) {
        if (outline == null) return;
        Session s = session(p);
        s.display = b;
        s.style = style;
        s.visibleUntil = System.currentTimeMillis() + cfg.displayMs;
        s.frame = 0;
        outline.draw(p, b, style, cfg.budget, s.frame++);
    }

    @EventHandler public void quit(PlayerQuitEvent e) { sessions.remove(e.getPlayer().getUniqueId()); }
    @EventHandler public void change(PlayerChangedWorldEvent e) { clearSelection(e.getPlayer()); }

    void clearSelection(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s != null) { s.first = null; s.display = null; }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void select(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Action action = e.getAction();
        if ((action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK)
                || p.isSneaking() || p.getGameMode() == GameMode.SPECTATOR
                || !p.hasPermission("hoeland.claim")) return;
        Block block = e.getClickedBlock();
        if (block == null) return;
        World world = block.getWorld();
        if (!cfg.worlds.isEmpty() && !cfg.worlds.contains(world.getName())) return;
        if (e.getHand() != EquipmentSlot.HAND) {
            if (p.getInventory().getItemInMainHand().getType() == Material.WOODEN_HOE) e.setCancelled(true);
            return;
        }
        if (e.getItem() == null || e.getItem().getType() != Material.WOODEN_HOE) return;
        e.setCancelled(true);
        Session s = session(p);
        long now = System.currentTimeMillis();
        int x = block.getX(), y = block.getY(), z = block.getZ();
        if (action == Action.LEFT_CLICK_BLOCK) {
            s.first = new Box(world.getUID(), x,y,z, x,y,z);
            s.selectedUntil = now + cfg.selectMs;
            show(p, s.first, Style.FIRST);
            tell(p, "§b起点 (" + x + ", " + y + ", " + z + ") §f右键对角方块即保存。§7潜行可正常耕地。");
            return;
        }
        Box a = s.first;
        if (a == null || now >= s.selectedUntil || !a.world.equals(world.getUID())) {
            s.first = null;
            tell(p, "请先左键选择起点。§7潜行可正常耕地。");
            return;
        }
        Box b = new Box(world.getUID(), a.x0,a.y0,a.z0, x,y,z);
        String reason = reject(p, b);
        if (reason != null) {
            show(p, b, Style.REJECTED);
            tell(p, "§c" + reason + "§7 起点保留，右键可重选终点。");
            return;
        }
        try {
            Claim c = claims.add(p.getUniqueId(), p.getName(), world.getName(), b);
            s.undo = c.id;
            s.undoUntil = now + 60000L;
            s.first = null;
            show(p, b, Style.SAVED);
            tell(p, "§a已圈地 " + c.shown() + " §f" + b.size() + "，共 " + b.volume() + " 格。§b打开 /home 管理。");
            tell(p, "§7" + b.range() + "  §e60 秒内可在 /home 撤销圈地。");
        } catch (IOException ex) { failed(p, ex); }
    }

    private String reject(Player p, Box b) {
        UUID id = p.getUniqueId();
        String limit = claims.limits.reject(id, cfg, claims.owned(id).size(), b);
        if (limit != null) return limit;
        Claim other = claims.conflict(b);
        return other == null ? null : "与 " + other.ownerName + " 的" + other.shown() + " 重叠。";
    }

    void failed(Player p, IOException ex) {
        logger.log(Level.SEVERE, "领地文件写入失败", ex);
        tell(p, "§c写入失败，领地记录未更改，请联系管理员。");
    }

    Claim standing(Player p) {
        Location l = p.getLocation();
        UUID w = p.getWorld().getUID();
        int x = l.getBlockX(), y = l.getBlockY(), z = l.getBlockZ();
        Claim c = claims.at(w,x,y,z);
        return c != null ? c : claims.at(w,x,y-1,z);
    }

    void describe(Player p, Claim c) {
        tell(p, "§a" + c.shown() + " §f" + c.ownerName + " · " + c.worldName + " · " + c.box.size());
        tell(p, "§7" + c.box.range());
    }

    String recentUndo(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null || s.undo == null || s.undoUntil <= System.currentTimeMillis()) return null;
        Claim recent = claims.get(s.undo);
        if (recent == null || !recent.owner.equals(p.getUniqueId())) return null;
        return recent.id;
    }

    boolean undo(Player p, String expected) {
        String id = recentUndo(p);
        if (id == null || expected == null || !id.equals(expected)) {
            tell(p, "没有可撤销的领地，或确认已过期。");
            return false;
        }
        Claim recent = claims.get(id);
        if (recent == null || !recent.owner.equals(p.getUniqueId()) || claims.get(recent.id) != recent) {
            tell(p, "没有可撤销的领地，或确认已过期。");
            return false;
        }
        return remove(p, recent);
    }

    void cancel(Player p) {
        clearSelection(p);
        tell(p, "已清除选点与预览，已保存领地不变。");
    }

    void showClaim(Player p, Claim c) {
        showClaim(p, c, false);
    }

    void showClaim(Player p, Claim c, boolean closeMenu) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "未找到领地。");
            return;
        }
        describe(p, c);
        if (!c.box.world.equals(p.getWorld().getUID())) tell(p, "请前往该世界查看边框。");
        else if (outline != null) {
            if (closeMenu) p.closeInventory();
            show(p, c.box, Style.SAVED);
            tell(p, "§7靠近边界 30 格内可见粒子。");
        } else tell(p, "粒子边框已关闭。");
    }

    boolean deleteClaim(Player p, Claim c) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "领地已不存在。");
            return false;
        }
        if (!c.owner.equals(p.getUniqueId()) && !p.hasPermission("hoeland.admin")) {
            tell(p, "§c你无权删除这块领地。");
            return false;
        }
        return remove(p, c);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) { sender.sendMessage("请在游戏中执行。"); return true; }
        menu.home((Player) sender);
        return true;
    }

    boolean remove(Player p, Claim c) {
        try {
            claims.delete(c);
            for (Session s : sessions.values()) {
                if (s.display == c.box) s.display = null;
                if (c.id.equals(s.undo)) s.undo = null;
            }
            tell(p, "已解除" + c.shown() + "，方块保留。");
            return true;
        } catch (IOException ex) { failed(p, ex); return false; }
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }
}
