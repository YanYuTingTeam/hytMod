package cn.yanyuting.clientmod.coremod;

import java.util.Map;
import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

@IFMLLoadingPlugin.TransformerExclusions({"cn.yanyuting.clientmod.coremod."})
@IFMLLoadingPlugin.Name(value="yytMod")
@IFMLLoadingPlugin.SortingIndex(value=1002)
public class CorePlugin
implements IFMLLoadingPlugin {
    public String[] getASMTransformerClass() {
        return new String[]{"cn.yanyuting.clientmod.coremod.CoreTransformer"};
    }

    public String getModContainerClass() {
        return null;
    }

    public String getSetupClass() {
        return null;
    }

    public void injectData(Map<String, Object> data) {
    }

    public String getAccessTransformerClass() {
        return null;
    }
}
