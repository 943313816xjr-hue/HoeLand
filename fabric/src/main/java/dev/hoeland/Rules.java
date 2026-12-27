package dev.hoeland;

import net.minecraft.item.Item;
import net.minecraft.item.Items;
import java.util.EnumSet;

/** A snapshot of one claim's environment rules and public permissions. */
final class Rules {
    enum Flag {
        PVP("玩家对战 PVP", Items.IRON_SWORD, true, "玩家近战、射击等伤害"),
        MONSTERS("怪物生成", Items.ZOMBIE_HEAD, true, "包括刷怪笼，不影响已有怪物"),
        EXPLOSION("爆炸破坏", Items.TNT, false, "仅控制爆炸对方块的破坏"),
        SPREAD("火焰蔓延", Items.FLINT_AND_STEEL, true, "火焰扩散及岩浆引燃"),
        BURN("方块烧毁", Items.OAK_LOG, false, "控制方块是否会被火烧毁"),
        INFLOW("外部液体流入", Items.WATER_BUCKET, false, "允许水和岩浆从外部流入"),
        MOB_CHANGE("怪物改动方块", Items.GRASS_BLOCK, true, "如末影人搬运方块，爆炸另设");

        final String title, detail;
        final Item icon;
        final boolean defaultOn;
        Flag(String title, Item icon, boolean defaultOn, String detail) {
            this.title = title;
            this.icon = icon;
            this.defaultOn = defaultOn;
            this.detail = detail;
        }
    }

    private final EnumSet<Flag> flags;
    private final EnumSet<Right> guests;

    final boolean lockRightClick;

    private Rules(EnumSet<Flag> flags, EnumSet<Right> guests, boolean lockRightClick) {
        this.lockRightClick = lockRightClick;
        this.flags = flags;
        this.guests = guests;
    }

    // Missing environment keys preserve 1.1 behavior. The new visitor lock defaults on. Unknown permissions are never granted.
    static Rules read(Data data) {
        EnumSet<Flag> flags = EnumSet.noneOf(Flag.class);
        EnumSet<Right> guests = EnumSet.noneOf(Right.class);
        for (Flag f : Flag.values()) {
            if (data == null ? f.defaultOn : data.getBoolean("rules." + f.name(), f.defaultOn)) flags.add(f);
        }
        if (data != null) for (Right r : Right.values())
            if (data.getBoolean("visitors." + r.name(),false)) guests.add(r);
        return new Rules(flags,guests,data == null || data.getBoolean("lock-visitor-right-click",true));
    }

    Rules toggleLock() { return new Rules(flags,guests,!lockRightClick); }

    void write(Data data) {
        data.set("lock-visitor-right-click",lockRightClick);
        for (Flag f : Flag.values()) data.set("rules." + f.name(), enabled(f));
        for (Right r : Right.values()) data.set("visitors." + r.name(), allowsGuest(r));
    }

    boolean enabled(Flag f) { return flags.contains(f); }
    boolean allowsGuest(Right r) { return guests.contains(r); }
    int guestCount() { return guests.size(); }

    Rules toggle(Flag f) {
        EnumSet<Flag> next = flags.clone();
        if (!next.remove(f)) next.add(f);
        return new Rules(next,guests,lockRightClick);
    }
    Rules toggle(Right r) {
        EnumSet<Right> next = guests.clone();
        if (!next.remove(r)) next.add(r);
        return new Rules(flags,next,lockRightClick);
    }
}
