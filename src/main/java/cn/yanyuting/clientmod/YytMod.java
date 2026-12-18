package cn.yanyuting.clientmod;

import cn.yanyuting.clientmod.gui.ChatEmojiPicker;
import cn.yanyuting.clientmod.player.nametag.Nameplates;
import com.hytmc.mod.ess.effect.DamageShower;
import com.hytmc.mod.ess.gui.TabNpcFix;
import com.hytmc.mod.ess.option.ModifyDefaultSetting;
import com.hytmc.mod.ess.player.animation.ModifyHandActive;
import com.hytmc.mod.ess.player.sprint.AutoSprint;
import com.netease.mc.pcmod.libs.proxy.IModProxy;
import com.netease.mc.pcmod.libs.proxy.ModProxy;

import java.util.ArrayList;
import java.util.List;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

@Mod(modid = YytMod.MOD_ID, name = YytMod.NAME, useMetadata = true)
public final class YytMod extends ModProxy {
    public static final String MOD_ID = "yytmod";
    public static final String NAME = "yytMod";

    private final List<IModProxy> modProxyList = new ArrayList<>();

    public YytMod() {
        this.registerModProxy(new AutoSprint());
        this.registerModProxy(new ModifyDefaultSetting());
        this.registerModProxy(new ModifyHandActive());
        this.registerModProxy(new Nameplates());
        this.registerModProxy(new DamageShower());
        this.registerModProxy(new ChatEmojiPicker());
        this.registerModProxy(new TabNpcFix());
    }

    private void registerModProxy(IModProxy modProxy) {
        this.modProxyList.add(modProxy);
    }

    @Override
    @Mod.EventHandler
    public void onFMLPreInit(FMLPreInitializationEvent event) {
        super.onFMLPreInit(event);
        this.modProxyList.forEach(iModProxy -> iModProxy.onFMLPreInit(event));
    }

    @Override
    @Mod.EventHandler
    public void onFMLInit(FMLInitializationEvent event) {
        super.onFMLInit(event);
        this.modProxyList.forEach(iModProxy -> iModProxy.onFMLInit(event));
    }

    @Override
    @Mod.EventHandler
    public void onFMLPostInit(FMLPostInitializationEvent event) {
        super.onFMLPostInit(event);
        this.modProxyList.forEach(iModProxy -> iModProxy.onFMLPostInit(event));
    }
}
