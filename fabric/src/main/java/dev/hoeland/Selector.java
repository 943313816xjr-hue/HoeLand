package dev.hoeland;

import dev.hoeland.Claims.Claim;
import dev.hoeland.Outline.Style;
import java.io.IOException;
import java.util.*;
import java.util.logging.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

final class Selector {
    private final MinecraftServer server;
    static final class Session {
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

    Selector(MinecraftServer server, Claims claims, Settings cfg, Logger logger, Menu menu) {
        this.server=server;
        this.menu = menu;
        this.claims = claims;
        this.cfg = cfg;
        this.logger = logger;
        outline = cfg.particles ? new Outline() : null;
    }

    static void tell(ServerPlayerEntity p, String s) { p.sendMessage(Text.literal("§3[木锄圈地] §f" + s),false); }

    private Session session(ServerPlayerEntity p) {
        return sessions.computeIfAbsent(p.getUuid(), u -> new Session());
    }

    void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Session>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID,Session> entry = it.next();
            Session s = entry.getValue();
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(entry.getKey());
            if (p == null) { it.remove(); continue; }
            if (s.undoUntil <= now) s.undo = null;
            if (s.first != null && s.selectedUntil <= now) {
                s.first = null;
                if (s.style != Style.SAVED) s.display = null;
                tell(p, "选点已超时，请重新左键选点。");
            }
            if (s.display != null) {
                if (s.visibleUntil <= now || !s.display.world.equals(HoeLand.dimension(p.getEntityWorld()))) s.display = null;
                else outline.draw(p, s.display, s.style, cfg.budget, s.frame++);
            }
            if (s.first == null && s.display == null && s.undo == null) it.remove();
        }
    }

    private void show(ServerPlayerEntity p, Box b, Style style) {
        if (outline == null) return;
        Session s = session(p);
        s.display = b;
        s.style = style;
        s.visibleUntil = System.currentTimeMillis() + cfg.displayMs;
        s.frame = 0;
        outline.draw(p, b, style, cfg.budget, s.frame++);
    }

    void quit(ServerPlayerEntity p) {sessions.remove(p.getUuid()); menu.close(p);}
    void clearSelection(ServerPlayerEntity p) {
        Session s = sessions.get(p.getUuid());
        if (s != null) { s.first = null; s.display = null; }
    }

    void select(ServerPlayerEntity p,BlockPos block,boolean left) {
        var world=p.getEntityWorld();
        Session s = session(p);
        long now = System.currentTimeMillis();
        int x = block.getX(), y = block.getY(), z = block.getZ();
        if (left) {
            s.first = new Box(HoeLand.dimension(world), x,y,z, x,y,z);
            s.selectedUntil = now + cfg.selectMs;
            show(p, s.first, Style.FIRST);
            tell(p, "§b起点 (" + x + ", " + y + ", " + z + ") §f右键对角方块即保存。§7潜行可正常耕地。");
            return;
        }
        Box a = s.first;
        if (a == null || now >= s.selectedUntil || !a.world.equals(HoeLand.dimension(world))) {
            s.first = null;
            tell(p, "请先左键选择起点。§7潜行可正常耕地。");
            return;
        }
        Box b = new Box(HoeLand.dimension(world), a.x0,a.y0,a.z0, x,y,z);
        String reason = reject(p, b);
        if (reason != null) {
            show(p, b, Style.REJECTED);
            tell(p, "§c" + reason + "§7 起点保留，右键可重选终点。");
            return;
        }
        try {
            Claim c = claims.add(p.getUuid(), p.getGameProfile().name(), HoeLand.name(world), b);
            s.undo = c.id;
            s.undoUntil = now + 60000L;
            s.first = null;
            show(p, b, Style.SAVED);
            tell(p, "§a已圈地 " + c.shown() + " §f" + b.size() + "，共 " + b.volume() + " 格。§b打开 /home 管理。");
            tell(p, "§7" + b.range() + "  §e60 秒内可在 /home 撤销圈地。");
        } catch (IOException ex) { failed(p, ex); }
    }

    private String reject(ServerPlayerEntity p, Box b) {
        UUID id = p.getUuid();
        String limit = claims.limits.reject(id, cfg, claims.owned(id).size(), b);
        if (limit != null) return limit;
        Claim other = claims.conflict(b);
        return other == null ? null : "与 " + other.ownerName + " 的 " + other.shown() + " 重叠。";
    }

    void failed(ServerPlayerEntity p, IOException ex) {
        logger.log(Level.SEVERE, "领地文件写入失败", ex);
        tell(p, "§c写入失败，领地记录未更改，请联系管理员。");
    }

    Claim standing(ServerPlayerEntity p) {
        BlockPos l = p.getBlockPos();
        UUID w = HoeLand.dimension(p.getEntityWorld());
        int x = l.getX(), y = l.getY(), z = l.getZ();
        Claim c = claims.at(w,x,y,z);
        return c != null ? c : claims.at(w,x,y-1,z);
    }

    void cancel(ServerPlayerEntity p) {
        clearSelection(p);
        tell(p, "已清除选点与预览，已保存领地不变。");
    }

    Claim undoable(ServerPlayerEntity p) {
        Session s = sessions.get(p.getUuid());
        if (s == null || s.undo == null || s.undoUntil <= System.currentTimeMillis()) return null;
        Claim recent = claims.get(s.undo);
        if (recent == null || !recent.owner.equals(p.getUuid())) return null;
        return recent;
    }

    boolean undo(ServerPlayerEntity p, String expectedId) {
        Claim recent = undoable(p);
        if (recent == null || expectedId == null || !expectedId.equals(recent.id)) {
            tell(p, "没有可撤销的领地，或撤销窗口已变化。");
            return false;
        }
        return remove(p, recent);
    }

    void showClaim(ServerPlayerEntity p, Claim c) {
        showClaim(p, c, false);
    }

    void showClaim(ServerPlayerEntity p, Claim c, boolean closeMenu) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "未找到领地。");
            return;
        }
        tell(p, "§a" + c.shown() + " §f" + c.ownerName + " · " + c.worldName + " · " + c.box.size());
        tell(p, "§7" + c.box.range());
        if (!c.box.world.equals(HoeLand.dimension(p.getEntityWorld()))) tell(p, "请前往该世界查看边框。");
        else if (outline != null) {
            if (closeMenu) p.closeHandledScreen();
            show(p,c.box,Style.SAVED);
            tell(p, "§7靠近边界 30 格内可见粒子。");
        } else tell(p, "粒子边框已关闭。");
    }

    boolean setHome(ServerPlayerEntity p, Claim c) {
        if (c == null || claims.get(c.id) != c || !c.owner.equals(p.getUuid())) {
            tell(p, "§c只能为自己仍持有的领地设置落点。");
            return false;
        }
        if (!c.box.world.equals(HoeLand.dimension(p.getEntityWorld()))) {
            tell(p, "§c请先进入该领地所在世界。");
            return false;
        }
        BlockPos feet = p.getBlockPos();
        int x = feet.getX(), y = feet.getY(), z = feet.getZ();
        if (!c.box.contains(x, y, z)) {
            tell(p, "§c请站在这块领地内再设置落点。");
            return false;
        }
        if (!Teleport.canStand(p.getEntityWorld(),c,x,y,z)) {
            tell(p,"§c落点需要安全地面，脚部与头部必须在领地内且无阻挡。");
            return false;
        }
        try {
            if (!claims.setHome(p.getUuid(), c, x, y, z)) {
                tell(p, "§e领地已变化，请重新选择。");
                return false;
            }
            tell(p, "§a已将 " + c.shown() + " 的落点设为 (" + x + ", " + y + ", " + z + ")。");
            return true;
        } catch (IOException ex) {
            failed(p, ex);
            return false;
        }
    }

    boolean delete(ServerPlayerEntity p, Claim c) {
        if (c == null || claims.get(c.id) != c) {
            tell(p, "§e领地已不存在。");
            return false;
        }
        if (!c.owner.equals(p.getUuid()) && !HoeLand.admin(p)) {
            tell(p, "§c你无权删除这块领地。");
            return false;
        }
        return remove(p, c);
    }

    private boolean remove(ServerPlayerEntity p, Claim c) {
        try {
            claims.delete(c);
            for (Session s : sessions.values()) {
                if (s.display == c.box) s.display = null;
                if (c.id.equals(s.undo)) s.undo = null;
            }
            tell(p, "已解除 " + c.shown() + "，方块保留。");
            return true;
        } catch (IOException ex) { failed(p, ex); return false; }
    }

    void open(ServerPlayerEntity p) { menu.home(p, 0); }
}
