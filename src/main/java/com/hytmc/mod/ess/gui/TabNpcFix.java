package com.hytmc.mod.ess.gui;

import com.netease.mc.pcmod.libs.util.Compat;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.util.EnumHandSide;

public final class TabNpcFix {
    private TabNpcFix() {}

    // Called only on the collection passed to the Tab renderer. The connection owns the original.
    public static Collection<NetworkPlayerInfo> visiblePlayers(Collection<NetworkPlayerInfo> players) {
        if (!Compat.isNewApi() || players.isEmpty()) {
            return players;
        }
        WorldClient world = Minecraft.getMinecraft().world;
        return world == null ? players : Modern.filter(players, world);
    }

    private static final class Modern {
        private static final DataParameter<Byte> MODEL_FLAG = findModelFlag();

        @SuppressWarnings("unchecked")
        private static DataParameter<Byte> findModelFlag() {
            Field field = Compat.findField(EntityPlayer.class, "field_184827_bp", "PLAYER_MODEL_FLAG");
            try {
                return field == null ? null : (DataParameter<Byte>) field.get(null);
            } catch (IllegalAccessException e) {
                return null;
            }
        }

        private static Collection<NetworkPlayerInfo> filter(Collection<NetworkPlayerInfo> players, WorldClient world) {
            if (MODEL_FLAG == null) {
                return players;
            }
            Set<String> hidden = new HashSet<>();
            for (EntityPlayer player : world.playerEntities) {
                if (player.getAlwaysRenderNameTagForRender() && player.getPrimaryHand() == EnumHandSide.RIGHT
                        && player.getDataManager().get(MODEL_FLAG) == (byte) -1) {
                    hidden.add(player.getName());
                }
            }
            if (hidden.isEmpty()) {
                return players;
            }
            List<NetworkPlayerInfo> visible = new ArrayList<>(players.size());
            for (NetworkPlayerInfo player : players) {
                if (!hidden.contains(player.getGameProfile().getName())) {
                    visible.add(player);
                }
            }
            return visible;
        }
    }
}
