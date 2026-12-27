package dev.hoeland;

import java.io.IOException;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

public final class HoeLand extends JavaPlugin {
    private Menu menu;

    @Override public void onDisable() {
        getServer().getMessenger().unregisterIncomingPluginChannel(this, RenameWire.CHANNEL);
        if (menu != null) menu.shutdown();
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        Settings settings = new Settings(getConfig());
        Claims claims;
        try {
            claims = new Claims(getDataFolder().toPath().resolve("claims"));
        } catch (IOException ex) {
            getLogger().log(Level.SEVERE, "领地读取失败，插件未启用，当前无领地保护。", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        menu = new Menu(claims,settings,getLogger(),task -> getServer().getScheduler().runTask(this,task));
        getServer().getPluginManager().registerEvents(menu,this);
        Selector selector = new Selector(claims, settings, getLogger(),menu);
        menu.bind(selector);
        menu.attach(this);
        getServer().getMessenger().registerIncomingPluginChannel(this, RenameWire.CHANNEL,
                (channel, player, message) -> {
                    if (!validRenamePayload(message)) return;
                    Runnable handle = () -> {
                        if (menu != null && player != null && player.isOnline()) menu.onRenamePayload(player, message);
                    };
                    if (Bukkit.isPrimaryThread()) handle.run();
                    else getServer().getScheduler().runTask(this, handle);
                });
        getCommand("home").setExecutor(selector);
        getCommand("home").setTabCompleter(selector);
        getCommand("homeadmin").setTabCompleter(selector);
        getCommand("homeadmin").setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof org.bukkit.entity.Player)) {
                sender.sendMessage("请在游戏中执行。");
                return true;
            }
            org.bukkit.entity.Player player = (org.bukkit.entity.Player) sender;
            if (!player.hasPermission("hoeland.admin")) {
                player.sendMessage("§c你没有权限使用该命令。");
                return true;
            }
            menu.admin(player);
            return true;
        });
        getServer().getPluginManager().registerEvents(selector, this);
        if (settings.protection) {
            getServer().getPluginManager().registerEvents(new Protection(claims), this);
            getServer().getPluginManager().registerEvents(new CombatAndMobs(claims), this);
        }
        getServer().getScheduler().runTaskTimer(this, selector::tick, 1L, settings.interval);
        getLogger().info("已加载 " + claims.count() + " 块领地。保护" + (settings.protection ? "已开启" : "已关闭"));
    }

    private static boolean validRenamePayload(byte[] message) {
        if (message == null || message.length == 0) return false;
        if (message[0] == RenameWire.OPEN) return message.length == 2;
        if (message[0] == RenameWire.SUBMIT) return message.length >= 6 && message.length <= 53;
        return false;
    }
}
