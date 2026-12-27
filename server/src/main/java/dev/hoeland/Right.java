package dev.hoeland;

import org.bukkit.Material;

enum Right {
    BREAK("破坏方块", Material.IRON_PICKAXE, "拆除容器还需开箱权限"),
    PLACE("放置方块", Material.BRICKS, "包括床、门等多格方块"),
    STORAGE("开箱与存取", Material.CHEST, "箱子、木桶、熔炉等容器"),
    DOOR("开关门", Material.OAK_DOOR, "门、活板门和栅栏门"),
    SWITCH("使用开关", Material.LEVER, "按钮、拉杆和压力板"),
    BUCKET("使用桶", Material.WATER_BUCKET, "装取、倾倒水或岩浆等"),
    USE("其他交互", Material.CRAFTING_TABLE, "工作台、床、耕地等");

    final String title, detail;
    final Material icon;
    Right(String title, Material icon, String detail) {
        this.title = title;
        this.icon = icon;
        this.detail = detail;
    }
}
