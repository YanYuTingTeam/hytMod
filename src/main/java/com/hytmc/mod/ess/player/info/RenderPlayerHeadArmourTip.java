package com.hytmc.mod.ess.player.info;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.Item;
import net.minecraft.util.ResourceLocation;

/** Values are the column index in a 256x256 atlas, in vanilla item ID order. */
public final class RenderPlayerHeadArmourTip {
    private static final ResourceLocation ATLAS =
            new ResourceLocation("ess", "textures/misc/armour.png");
    private static final EntityEquipmentSlot[] SLOTS = {
        EntityEquipmentSlot.HEAD,
        EntityEquipmentSlot.CHEST,
        EntityEquipmentSlot.LEGS,
        EntityEquipmentSlot.FEET,
        EntityEquipmentSlot.MAINHAND
    };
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
        for (EntityEquipmentSlot slot : SLOTS) {
            int tile = tile(Item.getIdFromItem(player.getItemStackFromSlot(slot).getItem()));
            if (tile >= 0 && (slot == EntityEquipmentSlot.MAINHAND) == (tile >= 20))
                icons[count++] = tile;
        }
        if (count == 0) return;
        Minecraft.getMinecraft().getTextureManager().bindTexture(ATLAS);
        GlStateManager.translate(-count * 4.5f, 0, 0);
        for (int i = 0; i < count; i++)
            Gui.drawScaledCustomSizeModalRect(
                    i * 9, 0, icons[i] % 16 * 16, icons[i] / 16 * 16, 16, 16, 9, 9, 256, 256);
    }
}
