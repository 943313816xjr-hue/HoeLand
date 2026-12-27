package dev.hoeland;

import net.minecraft.item.Item;
import net.minecraft.item.Items;

enum Right {
    BREAK("破坏方块", Items.IRON_PICKAXE, "拆除容器还需开箱权限"),
    PLACE("放置方块", Items.BRICKS, "包括床、门等多格方块"),
    STORAGE("开箱与存取", Items.CHEST, "箱子、木桶、熔炉等容器"),
    DOOR("开关门", Items.OAK_DOOR, "门、活板门和栅栏门"),
    SWITCH("使用开关", Items.LEVER, "按钮、拉杆和压力板"),
    BUCKET("使用桶", Items.WATER_BUCKET, "装取、倾倒水或岩浆等"),
    USE("其他交互", Items.CRAFTING_TABLE, "工作台、床、耕地等");

    final String title, detail;
    final Item icon;
    Right(String title, Item icon, String detail) {
        this.title = title;
        this.icon = icon;
        this.detail = detail;
    }
}
