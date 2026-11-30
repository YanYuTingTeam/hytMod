package com.hytmc.mod.ess.player.animation;

import com.hytmc.mod.ess.option.AnimationConfig;
import com.netease.mc.pcmod.libs.proxy.ModProxy;
import com.netease.mc.pcmod.libs.util.Compat;
import com.netease.mc.pcmod.libs.util.MinecraftUtil;
import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.MobEffects;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumHandSide;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderSpecificHandEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.ArrowLooseEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

@SideOnly(value=Side.CLIENT)
public class ModifyHandActive
extends ModProxy {
    private final Minecraft mc = MinecraftUtil.getMinecraft();

    public static boolean getCanStackBlock(ItemStack stack) {
        return stack.getItem() instanceof ItemSword;
    }

    @Override
    public void onFMLInit(FMLInitializationEvent event) {
        super.onFMLInit(event);
        if (!Compat.isNewApi()) {
            return;
        }
        MinecraftForge.EVENT_BUS.register((Object)new ModernHandler(this));
        MinecraftForge.EVENT_BUS.register(new SmoothSneak(mc));
    }

    @SideOnly(value=Side.CLIENT)
    public static class ModernHandler {
        private static final Field QUEUED_PRESSES = Compat.findField(KeyBinding.class, "pressTime", "field_151474_i");
        private static final Field[] EQUIP_PROGRESS = {
                Compat.findField(ItemRenderer.class, "equippedProgressMainHand", "field_187469_f"),
                Compat.findField(ItemRenderer.class, "equippedProgressOffHand", "field_187471_h")
        };
        private static final Field[] PREVIOUS_EQUIP_PROGRESS = {
                Compat.findField(ItemRenderer.class, "prevEquippedProgressMainHand", "field_187470_g"),
                Compat.findField(ItemRenderer.class, "prevEquippedProgressOffHand", "field_187472_i")
        };

        private final ModifyHandActive outer;
        private EnumHand newlyUsingHand;
        private float equipBeforeUse;
        private EntityPlayer groundSwingPlayer;
        private ItemStack groundSwingStack = ItemStack.EMPTY;
        private EnumHand groundSwingHand;
        private EntityPlayer pendingBowSwing;
        private EntityPlayer pendingUseReleaseSwing;

        ModernHandler(ModifyHandActive outer) {
            this.outer = outer;
        }

        @SubscribeEvent
        public void onRenderLiving(RenderLivingEvent.Pre<AbstractClientPlayer> evt) {
            if (!(evt.getEntity() instanceof AbstractClientPlayer)) {
                return;
            }
            AbstractClientPlayer player = (AbstractClientPlayer)evt.getEntity();
            if (!isBlockingWithSword(player)) {
                return;
            }
            ModelPlayer model = (ModelPlayer)evt.getRenderer().getMainModel();
            boolean offHandLeft = player.getActiveHand() == EnumHand.OFF_HAND && player.getPrimaryHand() == EnumHandSide.RIGHT;
            boolean mainHandLeft = player.getActiveHand() == EnumHand.MAIN_HAND && player.getPrimaryHand() == EnumHandSide.LEFT;
            if (offHandLeft || mainHandLeft) {
                if (model.leftArmPose == ModelBiped.ArmPose.ITEM) {
                    model.leftArmPose = ModelBiped.ArmPose.BLOCK;
                }
            } else if (model.rightArmPose == ModelBiped.ArmPose.ITEM) {
                model.rightArmPose = ModelBiped.ArmPose.BLOCK;
            }
        }

        @SubscribeEvent
        public void onRenderTick(TickEvent.RenderTickEvent evt) {
            Minecraft mc = outer.mc;
            EntityPlayer player = mc.player;
            if (evt.phase != TickEvent.Phase.END) {
                return;
            }
            if (player == null || !player.isEntityAlive() || !player.isHandActive() || !canSwingWhileUsing(player)) {
                clearGroundSwing();
                return;
            }
            if (!isGroundSwing(player)) {
                clearGroundSwing();
            }
            if (mc.gameSettings.keyBindAttack.isKeyDown()) {
                swingAtBlock(player);
            }
        }

        @SubscribeEvent
        public void onMouseInput(InputEvent.MouseInputEvent evt) {
            if (Mouse.getEventButton() >= 0 && Mouse.getEventButtonState()) {
                onAttackPress(Mouse.getEventButton() - 100);
            }
        }

        @SubscribeEvent
        public void onKeyInput(InputEvent.KeyInputEvent evt) {
            if (Keyboard.getEventKeyState() && !Keyboard.isRepeatEvent()) {
                int key = Keyboard.getEventKey();
                onAttackPress(key == Keyboard.KEY_NONE ? Keyboard.getEventCharacter() + 256 : key);
            }
        }

        private void onAttackPress(int keyCode) {
            Minecraft mc = outer.mc;
            EntityPlayer player = mc.player;
            if (!mc.gameSettings.keyBindAttack.isActiveAndMatches(keyCode) || !acceptsInput(player)) {
                return;
            }
            if (player.isHandActive() && canSwingWhileUsing(player)) {
                swingAtBlock(player);
            }
        }

        private boolean acceptsInput(EntityPlayer player) {
            Minecraft mc = outer.mc;
            return player != null && player.isEntityAlive() && !player.isSpectator() && !player.isRiding()
                    && mc.currentScreen == null && mc.inGameHasFocus && !mc.isGamePaused();
        }

        private static boolean isConsumeAction(EnumAction action) {
            return action == EnumAction.EAT || action == EnumAction.DRINK;
        }

        private static boolean mayBlockWithOffhandItem(EntityPlayer player) {
            EnumAction action = player.getHeldItemOffhand().getItemUseAction();
            return action == EnumAction.NONE || action == EnumAction.EAT && !player.canEat(false);
        }

        private void swingAtBlock(EntityPlayer player) {
            Minecraft mc = outer.mc;
            if (mc.currentScreen != null || !mc.inGameHasFocus || mc.isGamePaused()
                    || !mc.gameSettings.keyBindUseItem.isKeyDown()
                    || mc.objectMouseOver == null
                    || mc.objectMouseOver.typeOfHit != RayTraceResult.Type.BLOCK) {
                return;
            }

            if (!player.isSwingInProgress || player.swingProgressInt >= getSwingDuration(player) / 2) {
                // Acer restarts the vanilla stroke at its halfway point while both buttons are held.
                startLocalSwing(player, player.getActiveHand(), -1);
                groundSwingPlayer = player;
                groundSwingHand = player.getActiveHand();
                groundSwingStack = player.getActiveItemStack();
            }
        }

        private static boolean canSwingWhileUsing(EntityPlayer player) {
            if (!AnimationConfig.groundSwing) {
                return false;
            }
            ItemStack stack = player.getActiveItemStack();
            EnumAction action = stack.getItemUseAction();
            return getCanStackBlock(stack) || action == EnumAction.EAT || action == EnumAction.DRINK || action == EnumAction.BOW;
        }

        private boolean isGroundSwing(EntityPlayer player) {
            return player == groundSwingPlayer && player.isHandActive()
                    && player.getActiveHand() == groundSwingHand && player.swingingHand == groundSwingHand
                    && player.getActiveItemStack() == groundSwingStack
                    && (player.isSwingInProgress || player.prevSwingProgress > 0.0f);
        }

        private void clearGroundSwing() {
            groundSwingPlayer = null;
            groundSwingHand = null;
            groundSwingStack = ItemStack.EMPTY;
        }

        private static int getSwingDuration(EntityPlayer player) {
            PotionEffect haste = player.getActivePotionEffect(MobEffects.HASTE);
            if (haste != null) {
                return 5 - haste.getAmplifier();
            }
            PotionEffect fatigue = player.getActivePotionEffect(MobEffects.MINING_FATIGUE);
            return fatigue == null ? 6 : 8 + fatigue.getAmplifier() * 2;
        }

        private static boolean isBlockingWithSword(EntityPlayer player) {
            return player.isHandActive() && getCanStackBlock(player.getActiveItemStack());
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onItemUseStop(LivingEntityUseItemEvent.Stop event) {
            Minecraft mc = outer.mc;
            EntityPlayer player = mc.player;
            ItemStack stack = event.getItem();
            if (event.getEntityLiving() != player || !acceptsInput(player) || !player.isHandActive()
                    || stack != player.getActiveItemStack()
                    || !(getCanStackBlock(stack) || isConsumeAction(stack.getItemUseAction()))
                    || mc.gameSettings.keyBindUseItem.isKeyDown()) {
                return;
            }
            if (hasQueuedAttack(mc.gameSettings.keyBindAttack)) {
                clearGroundSwingOnRelease(player);
                pendingUseReleaseSwing = player;
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onBowRelease(ArrowLooseEvent event) {
            Minecraft mc = outer.mc;
            EntityPlayer player = event.getEntityPlayer();
            if (player != mc.player || !event.getWorld().isRemote || !player.isHandActive()
                    || event.getBow() != player.getActiveItemStack()) {
                return;
            }
            clearGroundSwingOnRelease(player);
            if (mc.currentScreen == null && mc.inGameHasFocus && !mc.gameSettings.keyBindUseItem.isKeyDown()
                    && event.hasAmmo() && event.getCharge() >= 0 && ItemBow.getArrowVelocity(event.getCharge()) >= 0.1f
                    && hasQueuedAttack(mc.gameSettings.keyBindAttack)) {
                pendingBowSwing = player;
            }
        }

        private void clearGroundSwingOnRelease(EntityPlayer player) {
            if (isGroundSwing(player)) {
                player.isSwingInProgress = false;
                player.swingProgressInt = 0;
                player.swingProgress = 0.0f;
                player.prevSwingProgress = 0.0f;
                clearGroundSwing();
            }
        }

        private static boolean hasQueuedAttack(KeyBinding key) {
            try {
                return QUEUED_PRESSES != null && QUEUED_PRESSES.getInt(key) > 0;
            } catch (IllegalAccessException ignored) {
                return false;
            }
        }

        private static void startLocalSwing(EntityPlayer player, EnumHand hand, int progress) {
            player.swingProgressInt = progress;
            player.isSwingInProgress = true;
            player.swingingHand = hand;
        }

        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent evt) {
            if (evt.phase != TickEvent.Phase.END) {
                return;
            }
            EntityPlayer player = outer.mc.player;
            if (pendingUseReleaseSwing != null) {
                if (pendingUseReleaseSwing == player && acceptsInput(player) && !player.isHandActive()
                        && !player.isSwingInProgress) {
                    // The release tick drains the real click before vanilla can start its swing.
                    startLocalSwing(player, EnumHand.MAIN_HAND, 0);
                }
                pendingUseReleaseSwing = null;
            }
            if (pendingBowSwing != null) {
                if (pendingBowSwing == player && player.isEntityAlive() && !player.isHandActive()
                        && outer.mc.currentScreen == null) {
                    // Minecraft consumes queued clicks on the tick that releases an active item.
                    player.swingProgress = 0.0f;
                    player.prevSwingProgress = 0.0f;
                    startLocalSwing(player, EnumHand.MAIN_HAND, 0);
                }
                pendingBowSwing = null;
            }
            if (newlyUsingHand == null) {
                return;
            }
            EnumHand usedHand = newlyUsingHand;
            newlyUsingHand = null;
            if (player == null || !player.isHandActive() || player.getActiveHand() != usedHand) {
                return;
            }
            int hand = usedHand.ordinal();
            ItemRenderer renderer = outer.mc.getItemRenderer();
            Field equip = EQUIP_PROGRESS[hand];
            Field previous = PREVIOUS_EQUIP_PROGRESS[hand];
            try {
                // A successful use can re-equip the same item on the client.
                if (previous.getFloat(renderer) == 0.0f) {
                    previous.setFloat(renderer, equipBeforeUse);
                    equip.setFloat(renderer, Math.max(equipBeforeUse, equip.getFloat(renderer)));
                }
            } catch (IllegalAccessException ignored) {
                // Keep the vanilla equip animation if those renderer fields are unavailable.
            }
        }

        @SubscribeEvent
        public void onRenderHand(RenderSpecificHandEvent evt) {
            EntityPlayer player = outer.mc.player;
            ItemStack stack = evt.getItemStack();
            if (player == null || stack.isEmpty()) {
                return;
            }

            boolean usingHand = player.isHandActive() && evt.getHand() == player.getActiveHand();
            ItemStack activeStack = player.getActiveItemStack();
            boolean usingStack = usingHand && matchesHeldItem(stack, activeStack);
            EnumAction action = stack.getItemUseAction();
            boolean blocking = usingStack && getCanStackBlock(stack);
            boolean consuming = usingStack && isConsumeAction(action);
            float swing = evt.getSwingProgress();
            if ((blocking || consuming) && evt.getHand() == EnumHand.OFF_HAND && player.swingingHand == EnumHand.MAIN_HAND) {
                // The event reports zero for the offhand while a native main-hand stroke is playing.
                swing = player.getSwingProgress(evt.getPartialTicks());
            }
            swing = MathHelper.clamp(swing, 0.0f, 1.0f);
            boolean drawing = usingStack && action == EnumAction.BOW && swing > 0.0f;
            boolean idleSwing = !player.isHandActive() && AnimationConfig.smoothSwordBlocking && swing > 0.0f
                    && getCanStackBlock(stack);
            if (!blocking && !drawing && !(consuming && swing > 0.0f) && !idleSwing) {
                return;
            }

            boolean rightHand = (evt.getHand() == EnumHand.MAIN_HAND ? player.getPrimaryHand()
                    : player.getPrimaryHand().opposite()) == EnumHandSide.RIGHT;
            float side = rightHand ? 1.0f : -1.0f;
            float equip = evt.getEquipProgress();
            float remainingTicks = player.getItemInUseCount() - evt.getPartialTicks() + 1.0f;
            GlStateManager.pushMatrix();
            try {
                if (blocking && AnimationConfig.smoothSwordBlocking) {
                    FirstPersonItemTransforms.acerBlock(side, equip, swing);
                } else if (blocking) {
                    FirstPersonItemTransforms.hardBlock(side, equip, swing);
                } else if (drawing) {
                    FirstPersonItemTransforms.drawBow(side, equip, swing, stack.getMaxItemUseDuration() - remainingTicks);
                } else if (consuming) {
                    FirstPersonItemTransforms.consume(side, equip, swing, remainingTicks, stack.getMaxItemUseDuration());
                } else {
                    FirstPersonItemTransforms.acerIdleSwing(side, equip, swing);
                }
                outer.mc.getItemRenderer().renderItemSide(player, stack, rightHand
                        ? ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND
                        : ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND, !rightHand);
            } finally {
                GlStateManager.popMatrix();
            }
            evt.setCanceled(true);
        }

        private static boolean matchesHeldItem(ItemStack rendered, ItemStack held) {
            return rendered == held || (ItemStack.areItemsEqualIgnoreDurability(rendered, held)
                    && ItemStack.areItemStackTagsEqual(rendered, held));
        }

        @SubscribeEvent
        public void onRightClickItem(PlayerInteractEvent.RightClickItem evt) {
            EntityPlayer player = evt.getEntityPlayer();
            if (!getCanStackBlock(evt.getItemStack())) {
                EnumAction action = evt.getItemStack().getItemUseAction();
                if (player == outer.mc.player && (action == EnumAction.BOW || isConsumeAction(action))) {
                    rememberEquipProgress(evt.getHand());
                }
                return;
            }
            if (mayBlockWithOffhandItem(player)) {
                player.setActiveHand(evt.getHand());
                if (AnimationConfig.smoothSwordBlocking && player == outer.mc.player && player.isHandActive()) {
                    rememberEquipProgress(evt.getHand());
                }
                evt.setCancellationResult(EnumActionResult.SUCCESS);
                evt.setCanceled(true);
            }
        }

        private void rememberEquipProgress(EnumHand hand) {
            int index = hand.ordinal();
            Field equip = EQUIP_PROGRESS[index];
            if (equip == null || PREVIOUS_EQUIP_PROGRESS[index] == null) {
                return;
            }
            try {
                equipBeforeUse = equip.getFloat(outer.mc.getItemRenderer());
                newlyUsingHand = hand;
            } catch (IllegalAccessException ignored) {
                // Keep the vanilla equip animation if those renderer fields are unavailable.
            }
        }

        @SubscribeEvent
        public void onItemUseStart(LivingEntityUseItemEvent.Start evt) {
            if (evt.getEntityLiving() == outer.mc.player) {
                clearGroundSwing();
            }
            if (evt.getEntityLiving() instanceof EntityPlayer && getCanStackBlock(evt.getItem())) {
                int swordUseDuration = 72000;
                evt.setDuration(swordUseDuration);
            }
        }
    }
}
