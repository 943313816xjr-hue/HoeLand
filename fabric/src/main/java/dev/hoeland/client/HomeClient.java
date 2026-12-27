package dev.hoeland.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.component.DataComponentTypes;

/** Upgrade the shared menu only after the first inventory sync. Never reopen it on page changes. */
public final class HomeClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        RenameBridge.register();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player != null && client.currentScreen instanceof AnvilScreen anvil) {
                RenameScreen.upgrade(client, anvil);
                return;
            }
            if (!(client.currentScreen instanceof GenericContainerScreen chest) || chest instanceof HomeScreen
                    || client.player == null || !"HoeLand · /home".equals(chest.getTitle().getString())) return;
            var menu = chest.getScreenHandler();
            if (menu.getRows() != 6 || menu != client.player.currentScreenHandler
                    || !menu.getSlot(4).getStack().contains(DataComponentTypes.CUSTOM_NAME)
                    || !menu.getSlot(53).getStack().isOf(net.minecraft.item.Items.BARRIER)) return;
            client.setScreen(new HomeScreen(menu,client.player.getInventory(),chest.getTitle()));
        });
    }
}
