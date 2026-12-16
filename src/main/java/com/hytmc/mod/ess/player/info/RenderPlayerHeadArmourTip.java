package com.hytmc.mod.ess.player.info;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

/** Values are the column index in a 256x256 atlas, in vanilla item ID order. */
public final class RenderPlayerHeadArmourTip {
    private static final ResourceLocation ATLAS =
            new ResourceLocation("ess", "textures/misc/armour.png");
    private static final int[] ARMOR = {16, 12, 0, 8, 4};

    public static int tile(int id) {
        if (id >= 298 && id <= 317) return ARMOR[(id - 298) / 4] + (id - 298) % 4;
        switch (id) {
            case 268:
                return 20;
            case 272:
                return 21;
            case 267:
                return 22;
            case 283:
                return 23;
            case 276:
                return 24;
            default:
                return -1;
        }
    }

    public static void draw(EntityPlayer player) {
        int[] icons = new int[5];
        int count = 0;
        // 两版背包 39 到 36 都是从头盔到靴子, 1.8.9 空槽为 null.
        for (int i = 0; i < icons.length; i++) {
            boolean hand = i == 4;
            ItemStack stack = hand ? player.inventory.getCurrentItem() : player.inventory.getStackInSlot(39 - i);
            if (stack == null) continue;
            int tile = tile(Item.getIdFromItem(stack.getItem()));
            if (tile >= 0 && hand == (tile >= 20)) icons[count++] = tile;
        }
        if (count == 0) return;
        Minecraft.getMinecraft().getTextureManager().bindTexture(ATLAS);
        GlStateManager.translate(-count * 4.5f, 0, 0);
        for (int i = 0; i < count; i++)
            Gui.drawScaledCustomSizeModalRect(
                    i * 9, 0, icons[i] % 16 * 16, icons[i] / 16 * 16, 16, 16, 9, 9, 256, 256);
    }
}
