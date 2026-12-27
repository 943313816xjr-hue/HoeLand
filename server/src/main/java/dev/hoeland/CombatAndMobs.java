package dev.hoeland;

import org.bukkit.Location;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.potion.PotionEffect;
import java.util.ArrayList;
import static dev.hoeland.Rules.Flag.*;

final class CombatAndMobs implements Listener {
    private final Claims claims;
    private final Class<?> enemy;
    private final java.lang.reflect.Method cloudType;

    CombatAndMobs(Claims claims) {
        this.claims = claims;
        Class<?> type;
        try { type = Class.forName("org.bukkit.entity.Enemy"); }
        catch (ClassNotFoundException legacy) { type = Monster.class; }
        this.enemy = type;
        java.lang.reflect.Method method;
        try { method = AreaEffectCloud.class.getMethod("getBasePotionType"); }
        catch (NoSuchMethodException old) { method = null; }
        cloudType = method;
    }

    private boolean monster(Entity e) {
        return enemy.isInstance(e) || e instanceof Monster || e instanceof Slime || e instanceof Ghast
                || e instanceof Phantom || e instanceof EnderDragon || e instanceof Shulker;
    }

    private boolean disabled(Location loc, Rules.Flag flag) {
        Claims.Claim c = claims.at(loc.getWorld().getUID(), loc.getBlockX(),loc.getBlockY(),loc.getBlockZ());
        return c!=null && !c.rules().enabled(flag);
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void spawn(CreatureSpawnEvent e) {
        if (monster(e.getEntity()) && disabled(e.getLocation(),MONSTERS)) e.setCancelled(true);
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void change(EntityChangeBlockEvent e) {
        if (monster(e.getEntity()) && disabled(e.getBlock().getLocation(),MOB_CHANGE)) e.setCancelled(true);
    }

    // A protected player cannot attack out of a no-PVP claim either.
    boolean prevent(Entity source, Entity victim) {
        if (!(victim instanceof Player)) return false;
        Object actor = source;
        if (source instanceof Projectile) actor = ((Projectile)source).getShooter();
        else if (source instanceof TNTPrimed) actor = ((TNTPrimed)source).getSource();
        else if (source instanceof AreaEffectCloud) actor = ((AreaEffectCloud)source).getSource();
        else if (source instanceof EvokerFangs) actor = ((EvokerFangs)source).getOwner();
        if (!(actor instanceof Player)) return false;
        Player attacker = (Player)actor;
        return !attacker.getUniqueId().equals(victim.getUniqueId())
                && (disabled(victim.getLocation(),PVP) || disabled(attacker.getLocation(),PVP));
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void damage(EntityDamageByEntityEvent e) {
        if (prevent(e.getDamager(),e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void fireAspect(EntityCombustByEntityEvent e) {
        if (prevent(e.getCombuster(),e.getEntity())) e.setCancelled(true);
    }

    private static boolean harmful(String name) {
        if (name.startsWith("LONG_")) name = name.substring(5);
        if (name.startsWith("STRONG_")) name = name.substring(7);
        switch (name) {
            case "HARM": case "HARMING": case "INSTANT_DAMAGE": case "POISON": case "WITHER":
            case "SLOW": case "SLOWNESS": case "WEAKNESS": case "BLINDNESS": return true;
            default: return false;
        }
    }

    private static boolean harmful(Iterable<PotionEffect> effects) {
        for (PotionEffect effect : effects) if (harmful(effect.getType().getName())) return true;
        return false;
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void splash(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof Player) || !harmful(e.getPotion().getEffects())) return;
        for (LivingEntity target : new ArrayList<>(e.getAffectedEntities()))
            if (prevent(e.getPotion(),target)) e.setIntensity(target,0.0);
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void cloud(AreaEffectCloudApplyEvent e) {
        AreaEffectCloud cloud = e.getEntity();
        if (!(cloud.getSource() instanceof Player)) return;
        boolean danger = harmful(cloud.getCustomEffects());
        if (!danger) {
            try {
                Object base = cloudType == null ? cloud.getBasePotionData().getType() : cloudType.invoke(cloud);
                danger = base instanceof Enum && harmful(((Enum<?>)base).name());
            } catch (ReflectiveOperationException ex) {
                danger = true;
            }
        }
        if (danger) e.getAffectedEntities().removeIf(target -> prevent(cloud,target));
    }
}
