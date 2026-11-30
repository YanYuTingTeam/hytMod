package com.mchyt.sidebarmod.core;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class SidebarTransformer {
    private static final String HOOK = "com/mchyt/sidebarmod/SidebarMod";
    private static final String SCOREBOARD_DESCRIPTOR =
            "(Lnet/minecraft/scoreboard/ScoreObjective;Lnet/minecraft/client/gui/ScaledResolution;)V";

    private SidebarTransformer() {
    }

    public static byte[] transform(String transformedName, byte[] original) {
        if (original == null || !"net.minecraft.client.gui.GuiIngame".equals(transformedName)) {
            return original;
        }
        ClassNode gui = new ClassNode();
        new ClassReader(original).accept(gui, 0);
        for (Object entry : gui.methods) {
            MethodNode method = (MethodNode) entry;
            if (!isScoreboardRenderer(method)) {
                continue;
            }
            AbstractInsnNode first = method.instructions.getFirst();
            while (first != null && first.getOpcode() < 0) {
                first = first.getNext();
            }
            if (first == null) {
                return original;
            }
            for (AbstractInsnNode insn = first; insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode && HOOK.equals(((MethodInsnNode) insn).owner)
                        && "renderSidebar".equals(((MethodInsnNode) insn).name)) {
                    return original;
                }
            }
            LabelNode vanilla = new LabelNode();
            InsnList hook = new InsnList();
            hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
            hook.add(new VarInsnNode(Opcodes.ALOAD, 2));
            hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "renderSidebar",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Z", false));
            hook.add(new JumpInsnNode(Opcodes.IFEQ, vanilla));
            hook.add(new InsnNode(Opcodes.RETURN));
            hook.add(vanilla);
            hook.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            method.instructions.insertBefore(first, hook);
            method.maxStack = Math.max(method.maxStack, 2);
            // Keep the original frames; recomputing all of them would load game classes during transformation.
            ClassWriter writer = new ClassWriter(0);
            gui.accept(writer);
            return writer.toByteArray();
        }
        return original;
    }

    private static boolean isScoreboardRenderer(MethodNode method) {
        if (SCOREBOARD_DESCRIPTOR.equals(method.desc)) {
            return "renderScoreboard".equals(method.name) || "func_180475_a".equals(method.name);
        }
        // Raw Mojang names when a launcher supplies the class before Forge's deobfuscation step.
        return "a".equals(method.name) && ("(Lauk;Lavr;)V".equals(method.desc)     // 1.8.9
                || "(Lbhg;Lbit;)V".equals(method.desc));                         // 1.12.2
    }
}
