package cn.yanyuting.clientmod.coremod;

import static org.objectweb.asm.Opcodes.*;

import net.minecraft.launchwrapper.IClassTransformer;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Runs after FML remapping. Keep client classes out of this class loader. */
public final class CoreTransformer implements IClassTransformer {
    private static final String CLIENT = "cn/yanyuting/clientmod/";
    private static final String GLYPHS = CLIENT + "text/Glyphs";
    private static final String FONT = "net.minecraft.client.gui.FontRenderer";
    private static final String CHAT = "net.minecraft.client.gui.GuiNewChat";
    private static final String COMPONENTS = "net.minecraft.client.gui.GuiUtilRenderComponents";
    private static final String PLAYER = "net.minecraft.client.renderer.entity.RenderPlayer";
    private static final String LIVING = "net.minecraft.client.renderer.entity.RenderLivingBase";
    private static final String OLD_LIVING = "net.minecraft.client.renderer.entity.RendererLivingEntity";
    private static final String WORLD = "net.minecraft.client.renderer.RenderGlobal";
    private static final String PLATES = CLIENT + "player/nametag/Nameplates";
    private static final String ARMOR =
            "net.minecraft.client.renderer.entity.layers.LayerBipedArmor";
    private static final String SHADOW = "yytmod$shadow";

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null
                || !(FONT.equals(transformedName)
                        || CHAT.equals(transformedName)
                        || COMPONENTS.equals(transformedName)
                        || PLAYER.equals(transformedName)
                        || LIVING.equals(transformedName)
                        || OLD_LIVING.equals(transformedName)
                        || WORLD.equals(transformedName)
                        || ARMOR.equals(transformedName))) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        if (FONT.equals(transformedName)) patchFont(node);
        else if (COMPONENTS.equals(transformedName)) patchChat(node);
        else if (CHAT.equals(transformedName)) {
            if (!patchLegacyChat(node)) return bytes;
        } else if (WORLD.equals(transformedName)) {
            for (MethodNode m : node.methods)
                if (named(m, "renderEntities", "func_180446_a")
                        && m.desc.equals(
                                "(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/renderer/culling/ICamera;F)V"))
                    m.instructions.insert(call(PLATES, "beginEntities", "()V"));
        } else if (LIVING.equals(transformedName) || OLD_LIVING.equals(transformedName)) {
            for (MethodNode m : node.methods) {
                if (!named(m, "renderName", "func_177067_a")
                        || !m.desc.equals("(Lnet/minecraft/entity/EntityLivingBase;DDD)V")) continue;
                InsnList code = new InsnList();
                code.add(new VarInsnNode(ALOAD, 0));
                code.add(new VarInsnNode(ALOAD, 1));
                for (int i = 2; i <= 6; i += 2) code.add(new VarInsnNode(DLOAD, i));
                code.add(call(PLATES, "defer", "(Ljava/lang/Object;Ljava/lang/Object;DDD)Z"));
                LabelNode original = new LabelNode();
                code.add(new JumpInsnNode(IFEQ, original));
                code.add(new InsnNode(RETURN));
                resume(code, original);
                m.instructions.insert(code);
            }
        } else if (PLAYER.equals(transformedName)) {
            replaceModel(node, "ModelPlayer", "JointPlayer", "(FZ)V");
            for (MethodNode m : node.methods) {
                boolean legacy = named(m, "renderOffsetLivingLabel", "func_177069_a")
                        && m.desc.equals(
                                "(Lnet/minecraft/client/entity/AbstractClientPlayer;DDDLjava/lang/String;FD)V");
                if (legacy || (named(m, "renderEntityName", "func_188296_a")
                        && m.desc.equals(
                                "(Lnet/minecraft/client/entity/AbstractClientPlayer;DDDLjava/lang/String;D)V"))) {
                    InsnList code = new InsnList();
                    code.add(new VarInsnNode(ALOAD, 1));
                    for (int i = 2; i <= 6; i += 2) code.add(new VarInsnNode(DLOAD, i));
                    code.add(new VarInsnNode(ALOAD, 8));
                    code.add(new VarInsnNode(DLOAD, legacy ? 10 : 9));
                    code.add(
                            call(
                                    PLATES,
                                    "render",
                                    "(Ljava/lang/Object;DDDLjava/lang/String;D)Z"));
                    LabelNode original = new LabelNode();
                    code.add(new JumpInsnNode(IFEQ, original));
                    code.add(new InsnNode(RETURN));
                    resume(code, original);
                    m.instructions.insert(code);
                }
            }
        } else replaceModel(node, "ModelBiped", "JointArmor", "(F)V");
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // Preserve the actual RenderPlayer and its existing Forge layers, including other mods' layers.
    private static void replaceModel(
            ClassNode c, String model, String replacement, String descriptor) {
        String from = "net/minecraft/client/model/" + model;
        String to = CLIENT + "player/animation/" + replacement;
        for (MethodNode m : c.methods)
            for (AbstractInsnNode n : m.instructions.toArray()) {
                if (!(n instanceof TypeInsnNode)
                        || n.getOpcode() != NEW
                        || !from.equals(((TypeInsnNode) n).desc)) continue;
                for (AbstractInsnNode next = n.getNext(); next != null; next = next.getNext()) {
                    if (next.getOpcode() != INVOKESPECIAL) continue;
                    MethodInsnNode init = (MethodInsnNode) next;
                    if (from.equals(init.owner)
                            && "<init>".equals(init.name)
                            && descriptor.equals(init.desc)) {
                        ((TypeInsnNode) n).desc = to;
                        init.owner = to;
                    }
                    break;
                }
            }
    }

    private static boolean patchLegacyChat(ClassNode c) {
        MethodNode draw = null, hit = null;
        for (MethodNode m : c.methods) {
            if (named(m, "drawChat", "func_146230_a") && m.desc.equals("(I)V")) draw = m;
            if (named(m, "getChatComponent", "func_146236_a")
                    && m.desc.equals("(II)Lnet/minecraft/util/IChatComponent;")) hit = m;
        }
        if (draw == null || hit == null) return false;

        // 仅成对替换 translate(2, 20, 0) 和 mouseY / scale - 27, 避免显示与点击错行.
        AbstractInsnNode y = chatOffset(draw, FCONST_2, 20f, FCONST_0);
        AbstractInsnNode bottom = chatOffset(hit, IDIV, 27, ISUB);
        if (y == null || bottom == null) return false;
        String picker = CLIENT + "gui/ChatEmojiPicker";
        draw.instructions.set(y, call(picker, "chatTranslateY", "()F"));
        hit.instructions.set(bottom, call(picker, "chatHitY", "()I"));
        return true;
    }

    private static AbstractInsnNode chatOffset(MethodNode m, int before, Number value, int after) {
        AbstractInsnNode[] code = m.instructions.toArray();
        AbstractInsnNode found = null;
        for (int i = 1; i + 1 < code.length; i++) {
            if (code[i - 1].getOpcode() != before || code[i + 1].getOpcode() != after) continue;
            AbstractInsnNode n = code[i];
            if ((n instanceof LdcInsnNode && value.equals(((LdcInsnNode) n).cst))
                    || (n.getOpcode() == BIPUSH && value.equals(((IntInsnNode) n).operand))) {
                if (found != null) return null;
                found = n;
            }
        }
        return found;
    }

    private static void patchChat(ClassNode c) {
        for (MethodNode m : c.methods) {
            if (!named(m, "splitText", "func_178908_a")
                    || !m.desc.startsWith("(Lnet/minecraft/util/text/ITextComponent;")) continue;
            // Only touch the mutable, flattened working list, before the first width calculation.
            for (AbstractInsnNode n : m.instructions.toArray()) {
                if (!(n instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) n;
                if (!call.owner.equals("com/google/common/collect/Lists")
                        || !call.name.equals("newArrayList")
                        || !call.desc.equals("(Ljava/lang/Iterable;)Ljava/util/ArrayList;"))
                    continue;
                InsnList code = new InsnList();
                code.add(new InsnNode(DUP));
                code.add(new VarInsnNode(ILOAD, 1));
                code.add(call(CLIENT + "text/ChatGlyphs", "prepare", "(Ljava/util/List;I)I"));
                code.add(new VarInsnNode(ISTORE, 1));
                m.instructions.insert(n, code);
                return;
            }
        }
    }

    private static void guardWrapBreak(MethodNode m) {
        for (AbstractInsnNode n : m.instructions.toArray()) {
            if (!(n instanceof MethodInsnNode)) continue;
            MethodInsnNode size = (MethodInsnNode) n;
            if (!size.name.equals("sizeStringToWidth") && !size.name.equals("func_78259_e"))
                continue;
            InsnList code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 1));
            code.add(call(GLYPHS, "wrapBreak", "(ILjava/lang/String;)I"));
            m.instructions.insert(n, code);
            return;
        }
    }

    private static void patchFont(ClassNode c) {
        for (FieldNode f : c.fields) if (f.name.equals(SHADOW)) return;
        c.fields.add(new FieldNode(ACC_PRIVATE, SHADOW, "Z", null, null));
        for (MethodNode m : c.methods) {
            InsnList code = new InsnList();
            boolean drawing = named(m, "renderStringAtPos", "func_78255_a");
            boolean wrapping = named(m, "wrapFormattedStringToWidth", "func_78280_d");
            if (drawing || wrapping || named(m, "getStringWidth", "func_78256_a")) {
                if (wrapping) guardWrapBreak(m);
                if (drawing) {
                    code.add(new VarInsnNode(ALOAD, 0));
                    code.add(new VarInsnNode(ILOAD, 2));
                    code.add(new FieldInsnNode(PUTFIELD, c.name, SHADOW, "Z"));
                }
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(call(GLYPHS, "compact", "(Ljava/lang/String;)Ljava/lang/String;"));
                code.add(new VarInsnNode(ASTORE, 1));
            } else if (named(m, "trimStringToWidth", "func_78262_a")
                    && m.desc.equals("(Ljava/lang/String;IZ)Ljava/lang/String;")) {
                LabelNode original = new LabelNode();
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(call(GLYPHS, "compact", "(Ljava/lang/String;)Ljava/lang/String;"));
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(new JumpInsnNode(IF_ACMPEQ, original));
                code.add(new VarInsnNode(ALOAD, 0));
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(new VarInsnNode(ILOAD, 2));
                code.add(new VarInsnNode(ILOAD, 3));
                code.add(
                        call(
                                CLIENT + "text/GlyphRenderer",
                                "trim",
                                "(Ljava/lang/Object;Ljava/lang/String;IZ)Ljava/lang/String;"));
                code.add(new InsnNode(ARETURN));
                resume(code, original);
            } else if (named(m, "renderChar", "func_181559_a")
                    || named(m, "getCharWidth", "func_78263_a")
                    // OptiFine measures strings, trims and wraps via this private float method.
                    || (m.name.equals("getCharWidthFloat") && m.desc.equals("(C)F"))) {
                LabelNode original = new LabelNode();
                code.add(new VarInsnNode(ILOAD, 1));
                code.add(call(GLYPHS, "isGlyph", "(C)Z"));
                code.add(new JumpInsnNode(IFEQ, original));
                code.add(new VarInsnNode(ILOAD, 1));
                if (m.desc.equals("(C)I") || m.desc.equals("(C)F")) {
                    code.add(call(GLYPHS, "width", "(C)I"));
                    boolean floating = m.desc.equals("(C)F");
                    if (floating) code.add(new InsnNode(I2F));
                    code.add(new InsnNode(floating ? FRETURN : IRETURN));
                } else {
                    boolean srg = m.name.startsWith("func_");
                    for (String field :
                            new String[] {
                                srg ? "field_78295_j" : "posX",
                                srg ? "field_78296_k" : "posY",
                                SHADOW
                            }) {
                        code.add(new VarInsnNode(ALOAD, 0));
                        code.add(
                                new FieldInsnNode(
                                        GETFIELD, c.name, field, SHADOW.equals(field) ? "Z" : "F"));
                    }
                    code.add(call(CLIENT + "text/GlyphRenderer", "draw", "(CFFZ)F"));
                    code.add(new InsnNode(FRETURN));
                }
                resume(code, original);
            } else continue;
            m.instructions.insert(code);
        }
    }

    private static boolean named(MethodNode m, String mcp, String srg) {
        return mcp.equals(m.name) || srg.equals(m.name);
    }

    private static MethodInsnNode call(String owner, String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, owner, name, desc, false);
    }

    private static void resume(InsnList list, LabelNode label) {
        list.add(label);
        list.add(new FrameNode(F_SAME, 0, null, 0, null));
    }
}
