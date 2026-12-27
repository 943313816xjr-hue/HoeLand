package dev.hoeland;

import dev.hoeland.Claims.Claim;
import java.lang.reflect.Method;
import java.util.*;
import org.bukkit.block.*;
import org.bukkit.entity.Player;
import org.bukkit.entity.Entity;
import org.bukkit.Location;
import static dev.hoeland.Rules.Flag.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.entity.HumanEntity;
import org.bukkit.Material;
import static dev.hoeland.Right.*;

final class Protection implements Listener {
    private final Claims claims;
    private final Map<UUID,Long> notices = new HashMap<>();
    private final Method bucketTarget;

    Protection(Claims claims) {
        this.claims = claims;
        Method m;
        try { m = PlayerBucketEvent.class.getMethod("getBlock"); }
        catch (NoSuchMethodException legacy) { m = null; }
        bucketTarget = m;
    }

    private Claim at(Block b) {
        return claims.at(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
    }

    private Claim at(Location l) {
        return claims.at(l.getWorld().getUID(),l.getBlockX(),l.getBlockY(),l.getBlockZ());
    }

    private boolean locked(Player p, Claim c) {
        if (c == null || !c.locked(p.getUniqueId()) || p.hasPermission("hoeland.admin")) return false;
        notifyDenied(p, "§c领地 #"+c.id+" 禁止陌生玩家使用右键。");
        return true;
    }

    // Run before the wooden hoe selector and include air clicks, which may start cancelled.
    @EventHandler(priority = EventPriority.LOWEST)
    public void rightClick(PlayerInteractEvent e) {
        if (e.getAction()!=Action.RIGHT_CLICK_BLOCK && e.getAction()!=Action.RIGHT_CLICK_AIR) return;
        Player p = e.getPlayer();
        if ((e.getClickedBlock()!=null && locked(p,at(e.getClickedBlock()))) || locked(p,at(p.getLocation()))) {
            e.setCancelled(true);
            e.setUseInteractedBlock(Event.Result.DENY);
            e.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void entityUse(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        if (locked(p,at(e.getRightClicked().getLocation())) || locked(p,at(p.getLocation()))) e.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void preciseUse(PlayerInteractAtEntityEvent e) { entityUse(e); }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void armorStand(PlayerArmorStandManipulateEvent e) { entityUse(e); }

    private boolean deny(Player p, Block b, Right r) {
        Claim c = at(b);
        if (c == null || c.allows(p.getUniqueId(),r) || p.hasPermission("hoeland.admin")) return false;
        notifyDenied(p,"§c领地 #" + c.id + " 未授权「" + r.title + "」。");
        return true;
    }

    private void notifyDenied(Player p, String message) {
        long now = System.currentTimeMillis();
        if (now - notices.getOrDefault(p.getUniqueId(), 0L) >= 1500) {
            notices.put(p.getUniqueId(), now);
            Selector.tell(p, message);
        }
    }

    @EventHandler public void quit(PlayerQuitEvent e) { notices.remove(e.getPlayer().getUniqueId()); }

    static Right category(Material type) {
        String n = type.name();
        if (n.equals("CHEST") || n.endsWith("_CHEST") || n.endsWith("SHULKER_BOX")
                || n.endsWith("FURNACE") || n.equals("SMOKER") || n.equals("BARREL")
                || n.equals("HOPPER") || n.equals("DROPPER") || n.equals("DISPENSER")
                || n.equals("BREWING_STAND") || n.equals("CRAFTER") || n.equals("DECORATED_POT")
                || n.equals("CHISELED_BOOKSHELF") || n.equals("LECTERN")) return STORAGE;
        if (n.endsWith("_DOOR") || n.endsWith("_TRAPDOOR") || n.endsWith("_FENCE_GATE")) return DOOR;
        if (n.equals("LEVER") || n.endsWith("_BUTTON") || n.endsWith("_PRESSURE_PLATE")) return SWITCH;
        return USE;
    }

    private boolean denyBreak(Player p, Block b) {
        return deny(p,b,BREAK) || (category(b.getType()) == STORAGE && deny(p,b,STORAGE));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interact(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        Claim c = at(b);
        Player p = e.getPlayer();
        if (c == null || c.owner.equals(p.getUniqueId()) || p.hasPermission("hoeland.admin")) return;
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) {
            if (denyBreak(p,b)) e.setCancelled(true);
            return;
        }
        Right r = category(b.getType());
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getItem() != null) {
            Material held = e.getItem().getType();
            // Placing against a surface must work without granting general interaction.
            // The actual destination is checked again by the place / bucket events.
            Right item = held.name().endsWith("BUCKET") ? BUCKET : held.isBlock() ? PLACE : null;
            if (item != null && (p.isSneaking() || (r == USE && !b.getType().isInteractable()))) {
                if (deny(p,b,item)) e.setCancelled(true);
                else if (p.isSneaking() && !c.allows(p.getUniqueId(),r) && e.useItemInHand() != Event.Result.DENY) {
                    e.setUseInteractedBlock(Event.Result.DENY);
                    e.setUseItemInHand(Event.Result.ALLOW);
                }
                return;
            }
        }
        if (deny(p,b,r)) e.setCancelled(true);
    }

    // Check both halves of a double chest, including after a member loses access.
    boolean blocked(HumanEntity human, InventoryHolder holder) {
        if (!(human instanceof Player)) return false;
        if (holder instanceof DoubleChest) {
            DoubleChest chest = (DoubleChest) holder;
            return blocked(human,chest.getLeftSide()) || blocked(human,chest.getRightSide());
        }
        if (holder instanceof Entity && !(holder instanceof HumanEntity))
            return locked((Player)human,at(((Entity)holder).getLocation()));
        if (!(holder instanceof BlockState) || !((BlockState)holder).isPlaced()) return false;
        Block block = ((BlockState)holder).getBlock();
        return locked((Player)human,at(block)) || deny((Player)human,block,category(block.getType()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void open(InventoryOpenEvent e) {
        if (blocked(e.getPlayer(),e.getInventory().getHolder())) e.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void click(InventoryClickEvent e) {
        if (blocked(e.getWhoClicked(),e.getInventory().getHolder())) e.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drag(InventoryDragEvent e) {
        if (blocked(e.getWhoClicked(),e.getInventory().getHolder())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void breakBlock(BlockBreakEvent e) {
        if (denyBreak(e.getPlayer(), e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent e) {
        if (deny(e.getPlayer(), e.getBlockPlaced(),PLACE)) { e.setCancelled(true); return; }
        if (e instanceof BlockMultiPlaceEvent) {
            for (BlockState state : ((BlockMultiPlaceEvent)e).getReplacedBlockStates())
                if (deny(e.getPlayer(),state.getBlock(),PLACE)) { e.setCancelled(true); return; }
        }
    }

    private boolean bucket(PlayerBucketEvent e, boolean empty) {
        if (bucketTarget != null) {
            try {
                Block target = (Block)bucketTarget.invoke(e);
                if (target != null) return deny(e.getPlayer(),target,BUCKET);
            }
            catch (ReflectiveOperationException ex) { return true; }
        }
        Block clicked = e.getBlockClicked();
        return deny(e.getPlayer(), clicked,BUCKET) || (empty && deny(e.getPlayer(), clicked.getRelative(e.getBlockFace()),BUCKET));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void fill(PlayerBucketFillEvent e) { if (bucket(e,false)) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void empty(PlayerBucketEmptyEvent e) { if (bucket(e,true)) e.setCancelled(true); }

    private boolean disabled(Block b, Rules.Flag flag) {
        Claim c = at(b);
        return c != null && !c.rules().enabled(flag);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void explosion(EntityExplodeEvent e) { e.blockList().removeIf(b -> disabled(b,EXPLOSION)); }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void blast(BlockExplodeEvent e) { e.blockList().removeIf(b -> disabled(b,EXPLOSION)); }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void burn(BlockBurnEvent e) { if (disabled(e.getBlock(),BURN)) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void ignite(BlockIgniteEvent e) {
        if ((e.getCause()==BlockIgniteEvent.IgniteCause.SPREAD || e.getCause()==BlockIgniteEvent.IgniteCause.LAVA)
                && disabled(e.getBlock(),SPREAD)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void spread(BlockSpreadEvent e) {
        String next = e.getNewState().getType().name();
        if (("FIRE".equals(next) || "SOUL_FIRE".equals(next)) && disabled(e.getBlock(),SPREAD)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void flow(BlockFromToEvent e) {
        Claim dest = at(e.getToBlock());
        if (dest != null && !dest.rules().enabled(INFLOW) && dest != at(e.getBlock())) e.setCancelled(true);
    }

    private void piston(BlockPistonEvent e, List<Block> blocks) {
        Claim origin = at(e.getBlock());
        BlockFace dir = e.getDirection();
        if (e instanceof BlockPistonExtendEvent && at(e.getBlock().getRelative(dir)) != origin) {
            e.setCancelled(true);
            return;
        }
        for (Block b : blocks) {
            if (at(b) != origin || at(b.getRelative(dir)) != origin) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void extend(BlockPistonExtendEvent e) { piston(e,e.getBlocks()); }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void retract(BlockPistonRetractEvent e) { piston(e,e.getBlocks()); }
}
