package dev.hoeland;

import dev.hoeland.Claims.Claim;
import java.util.List;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.AnvilScreenHandler;
import net.minecraft.screen.ScreenHandlerContext;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** Virtual anvil used only to type a claim name. No real items, XP, or drops. */
final class Rename extends AnvilScreenHandler {
    final ServerPlayerEntity viewer;
    final Claim claim;
    final boolean fromAll;
    private final Menu menu;
    private String typed;
    private String outputError;
    private String errorTyped;
    boolean previewing;
    boolean closed;

    Rename(int sync, PlayerInventory inventory, Menu menu, ServerPlayerEntity viewer, Claim claim, boolean fromAll) {
        super(sync, inventory, ScreenHandlerContext.EMPTY);
        this.menu = menu;
        this.viewer = viewer;
        this.claim = claim;
        this.fromAll = fromAll;
        this.typed = claim.renamed() ? claim.customName() : "新领地";
        input.setStack(0, inputPaper(claim, typed));
        input.setStack(1, ItemStack.EMPTY);
        updateResult();
    }

    static ItemStack paper(String name) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name));
        return stack;
    }

    static ItemStack inputPaper(Claim claim, String name) {
        ItemStack stack = paper(name);
        stack.set(DataComponentTypes.LORE, new LoreComponent(List.of(
                Text.literal("领地编号 #" + claim.id),
                Text.literal(claim.label()),
                Text.literal(claim.worldName))));
        return stack;
    }

    String typed() { return typed; }

    void showPreviewError(String plain) {
        outputError = plain;
        errorTyped = typed;
        updateResult();
    }

    @Override protected boolean canUse(net.minecraft.block.BlockState state) { return true; }
    @Override public boolean canUse(PlayerEntity user) {
        return user == viewer && !closed && HoeLand.active != null && HoeLand.active.claims.get(claim.id) == claim
                && claim.owner.equals(viewer.getUuid());
    }
    @Override public ItemStack quickMove(PlayerEntity user, int slot) { return ItemStack.EMPTY; }
    @Override protected boolean canTakeOutput(PlayerEntity player, boolean present) { return false; }
    @Override protected void onTakeOutput(PlayerEntity player, ItemStack stack) {}
    @Override public int getLevelCost() { return 0; }

    @Override public boolean setNewItemName(String name) {
        typed = name == null ? "" : name;
        if (errorTyped != null && !typed.equals(errorTyped)) {
            outputError = null;
            errorTyped = null;
        }
        updateResult();
        return true;
    }

    @Override public void updateResult() {
        if (closed || claim == null || typed == null) return;
        if (input.getStack(0).isEmpty() || !input.getStack(0).isOf(Items.PAPER))
            input.setStack(0, inputPaper(claim, claim.renamed() ? claim.customName() : "新领地"));
        if (!input.getStack(1).isEmpty()) input.setStack(1, ItemStack.EMPTY);
        ItemStack result = paper(typed.isBlank() ? " " : typed);
        if (outputError != null) result.set(DataComponentTypes.LORE, new LoreComponent(List.of(Text.literal(outputError))));
        output.setStack(0, result);
        sendContentUpdates();
    }

    @Override public void onContentChanged(net.minecraft.inventory.Inventory inventory) {
        if (closed || claim == null || typed == null) return;
        updateResult();
    }

    @Override public void onSlotClick(int slot, int button, SlotActionType action, PlayerEntity user) {
        if (user != viewer || closed) return;
        if (slot == OUTPUT_ID && action == SlotActionType.PICKUP && button == 0) menu.previewRename(this);
        updateResult();
        syncState();
    }

    @Override public void onClosed(PlayerEntity player) {
        closed = true;
        input.setStack(0, ItemStack.EMPTY);
        input.setStack(1, ItemStack.EMPTY);
        output.setStack(0, ItemStack.EMPTY);
        super.onClosed(player);
        menu.closedRename(this);
    }
}
