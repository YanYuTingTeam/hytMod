package com.hytmc.mod.ess.coremod;

import com.mchyt.sidebarmod.core.SidebarTransformer;
import net.minecraft.launchwrapper.IClassTransformer;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class CoreTransformer implements IClassTransformer {
    private static final String FILTER = "com/hytmc/mod/ess/gui/TabNpcFix";
    private static final String COLLECTION = "Ljava/util/Collection;";

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        if ("net.minecraft.client.gui.GuiIngame".equals(transformedName)) {
            return SidebarTransformer.transform(transformedName, bytes);
        }
        if (!"net.minecraft.client.gui.GuiPlayerTabOverlay".equals(transformedName)) {
            return bytes;
        }
        ClassNode overlay = new ClassNode();
        new ClassReader(bytes).accept(overlay, 0);
        for (Object entry : overlay.methods) {
            MethodNode method = (MethodNode) entry;
            if (!isRenderPlayerList(method)) {
                continue;
            }
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode)) {
                    continue;
                }
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (!isPlayerInfoLookup(call)) {
                    continue;
                }
                AbstractInsnNode next = call.getNext();
                if (next instanceof MethodInsnNode && FILTER.equals(((MethodInsnNode) next).owner)) {
                    return bytes;
                }
                // The filter consumes and returns a Collection; stack depth and frames stay valid.
                method.instructions.insert(call, new MethodInsnNode(Opcodes.INVOKESTATIC, FILTER,
                        "visiblePlayers", "(" + COLLECTION + ")" + COLLECTION, false));
                ClassWriter writer = new ClassWriter(0);
                overlay.accept(writer);
                return writer.toByteArray();
            }
        }
        LogManager.getLogger("hytMod").warn("Tab list lookup not found; keeping the original renderer.");
        return bytes;
    }

    private static boolean isRenderPlayerList(MethodNode method) {
        if ("renderPlayerlist".equals(method.name) || "func_175249_a".equals(method.name)) {
            return "(ILnet/minecraft/scoreboard/Scoreboard;Lnet/minecraft/scoreboard/ScoreObjective;)V".equals(method.desc);
        }
        return "a".equals(method.name) && ("(ILauo;Lauk;)V".equals(method.desc) || "(ILbhk;Lbhg;)V".equals(method.desc));
    }

    private static boolean isPlayerInfoLookup(MethodInsnNode call) {
        if (call.getOpcode() != Opcodes.INVOKEVIRTUAL || !("()" + COLLECTION).equals(call.desc)) {
            return false;
        }
        if ("net/minecraft/client/network/NetHandlerPlayClient".equals(call.owner)) {
            return "getPlayerInfoMap".equals(call.name) || "func_175106_d".equals(call.name);
        }
        return "d".equals(call.name) && ("bcy".equals(call.owner) || "brz".equals(call.owner));
    }
}
