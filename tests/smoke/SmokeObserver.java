package hyt.smoke;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** Runs against the SRG names exposed by each actual Forge client. Test JAR only. */
@Mod(modid = "hytsmoke", name = "hytMod integration check", version = "1", dependencies = "required-after:ess", acceptableRemoteVersions = "*")
public class SmokeObserver {
    private boolean startingWorld;
    private boolean done;
    private int inWorldTicks;
    private Object sprint;
    private boolean originalSprint;
    private Object damage;

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void clientTick(TickEvent.ClientTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END) return;
        try {
            Class<?> minecraft = Class.forName("net.minecraft.client.Minecraft");
            Object client = minecraft.getMethod("func_71410_x").invoke(null);
            Object screen = minecraft.getField("field_71462_r").get(client);
            if (!startingWorld && screen != null && screen.getClass().getName().equals("net.minecraft.client.gui.GuiMainMenu")) {
                startingWorld = true;
                startWorld(minecraft, client);
                return;
            }
            Object player = minecraft.getField("field_71439_g").get(client);
            if (startingWorld && player != null) {
                ++inWorldTicks;
                if (inWorldTicks == 56) {
                    sprint = component("AutoSprint");
                    damage = component("DamageShower");
                    originalSprint = field(sprint, "enabled").getBoolean(sprint);
                    pressSprint(true);
                    player.getClass().getMethod("func_70606_j", float.class).invoke(player, 19.5f);
                } else if (inWorldTicks == 58) {
                    pressSprint(false);
                    player.getClass().getMethod("func_70606_j", float.class).invoke(player, 18.5f);
                } else if (inWorldTicks == 60) {
                    done = true;
                    require(field(sprint, "enabled").getBoolean(sprint) != originalSprint, "Sprint key did not toggle");
                    boolean onePoint = false;
                    for (Object number : (Collection<?>) field(damage, "damageInfoSet").get(damage)) {
                        if (field(number, "subtract").getInt(number) == 1) onePoint = true;
                    }
                    require(onePoint, "No one-point damage number after a fractional-health hit");
                    verify(minecraft, client);
                    finish("PASS");
                    minecraft.getMethod("func_71400_g").invoke(client);
                }
            }
        } catch (Throwable error) {
            done = true;
            StringWriter stack = new StringWriter();
            error.printStackTrace(new PrintWriter(stack));
            finish(stack.toString());
            FMLCommonHandler.instance().exitJava(1, false);
        }
    }

    private static void startWorld(Class<?> minecraft, Object client) throws Exception {
        Class<?> settings = Class.forName("net.minecraft.world.WorldSettings");
        Class<?> type = Class.forName("net.minecraft.world.WorldType");
        for (Constructor<?> constructor : settings.getConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == 5 && parameters[0] == long.class && parameters[1].isEnum()) {
                Object survival = null;
                for (Object mode : parameters[1].getEnumConstants()) {
                    if (((Enum<?>) mode).name().equals("SURVIVAL")) survival = mode;
                }
                require(survival != null, "Survival game type missing");
                Object flat = type.getField("field_77138_c").get(null);
                Object world = constructor.newInstance(42L, survival, false, false, flat);
                minecraft.getMethod("func_71371_a", String.class, String.class, settings)
                        .invoke(client, "hyt-smoke", "hyt-smoke", world);
                return;
            }
        }
        throw new AssertionError("World settings constructor missing");
    }

    private static void verify(Class<?> minecraft, Object client) throws Exception {
        for (String mod : new String[]{"ess", "libs", "sidebarmod"}) {
            require(Loader.isModLoaded(mod), mod + " did not load");
        }
        Object options = minecraft.getField("field_71474_y").get(client);
        Class<?> settings = options.getClass();
        require(settings.getField("field_74335_Z").getInt(options) == 3, "GUI scale changed");
        boolean modern = "1.12.2".equals(System.getProperty("hyt.smoke.version"));
        Method soundLevel = method(settings, modern ? "func_186711_a" : "func_151438_a");
        int checked = 0;
        for (Object category : soundLevel.getParameterTypes()[0].getEnumConstants()) {
            String name = ((Enum<?>) category).name();
            if (name.equals("MASTER") || name.equals("MUSIC")) {
                float expected = name.equals("MASTER") ? 0.37f : 0.23f;
                float actual = (Float) soundLevel.invoke(options, category);
                require(Math.abs(actual - expected) < 0.001f, name + " volume changed to " + actual);
                ++checked;
            }
        }
        require(checked == 2, "Missing sound categories");
        if (modern) {
            require(settings.getField("field_189989_R").getBoolean(options), "Automatic jump changed");
            require(settings.getField("field_186716_M").getInt(options) == 1, "Attack indicator changed");
            Object advancements = settings.getField("field_194146_ao").get(options);
            require((Integer) advancements.getClass().getMethod("func_151463_i").invoke(advancements) == 38,
                    "Advancements key changed");
        }
        Object hud = minecraft.getField("field_71456_v").get(client);
        require(hud.getClass().getName().equals("net.minecraftforge.client.GuiIngameForge"),
                "Forge HUD replaced by " + hud.getClass().getName());
        Object scoreboard = verifySidebar(minecraft, client, hud);
        verifyTab(minecraft, client, hud, scoreboard, modern);
        if (modern) verifyPreset(minecraft, client, options);
    }

    private static Object component(String name) throws Exception {
        Object ess = Loader.instance().getIndexedModList().get("ess").getMod();
        for (Object component : (List<?>) field(ess, "modProxyList").get(ess)) {
            if (component.getClass().getSimpleName().equals(name)) return component;
        }
        throw new AssertionError("Ess component missing: " + name);
    }

    private void pressSprint(boolean pressed) throws Exception {
        Object key = field(sprint, "sprintKey").get(null);
        int code = (Integer) method(key.getClass(), "func_151463_i").invoke(key);
        key.getClass().getMethod("func_74510_a", int.class, boolean.class).invoke(null, code, pressed);
    }

    private static Object verifySidebar(Class<?> minecraft, Object client, Object hud) throws Exception {
        Class<?> boardType = Class.forName("net.minecraft.scoreboard.Scoreboard");
        Object board = boardType.getConstructor().newInstance();
        Method add = method(boardType, "func_96535_a");
        Object dummyCriteria = add.getParameterTypes()[1].getField("field_96641_b").get(null);
        Object objective = add.invoke(board, "Test", dummyCriteria);
        Method getScore = method(boardType, "func_96529_a");
        String winner = "HighestVisibleScore";
        for (int i = 1; i <= 17; ++i) {
            String name = i == 17 ? "#invisible" : i == 16 ? winner : "p" + i;
            Object score = getScore.invoke(board, name, objective);
            score.getClass().getMethod("func_96647_c", int.class).invoke(score, i);
        }
        Object resolution = Class.forName("net.minecraft.client.gui.ScaledResolution").getConstructor(minecraft).newInstance(client);
        Method draw = Class.forName("net.minecraft.client.gui.GuiIngame").getDeclaredMethod("func_180475_a", objective.getClass(), resolution.getClass());
        draw.setAccessible(true);
        draw.invoke(hud, objective, resolution);
        Object mod = Loader.instance().getIndexedModList().get("sidebarmod").getMod();
        Object sidebar = mod.getClass().getMethod("getSidebarGui").invoke(mod);
        Object font = minecraft.getField("field_71466_p").get(client);
        int expectedWidth = (Integer) font.getClass().getMethod("func_78256_a", String.class).invoke(font, winner);
        int lineHeight = font.getClass().getField("field_78288_b").getInt(font);
        require(field(sidebar, "sidebarHeight").getInt(sidebar) == 15 * lineHeight, "Expected 15 scoreboard lines");
        require(field(sidebar, "sidebarWidth").getInt(sidebar) == expectedWidth, "The longest, highest scoring name was not rendered");
        return board;
    }

    private static void verifyTab(Class<?> minecraft, Object client, Object hud, Object board, boolean modern) throws Exception {
        Object connection = minecraft.getMethod("func_147114_u").invoke(client);
        Collection<?> connected = (Collection<?>) method(connection.getClass(), "func_175106_d").invoke(connection);
        require(!connected.isEmpty(), "Empty single-player connection list");
        List<?> original = new ArrayList<>(connected);
        if (modern) {
            Object player = minecraft.getField("field_71439_g").get(client);
            Object data = method(player.getClass(), "func_184212_Q").invoke(player);
            Object modelFlag = field(player, "field_184827_bp").get(null);
            method(data.getClass(), "func_187227_b").invoke(data, modelFlag, (byte) -1);
        }
        Collection<?> visible = (Collection<?>) Class.forName("com.hytmc.mod.ess.gui.TabNpcFix")
                .getMethod("visiblePlayers", Collection.class).invoke(null, connected);
        require(visible.size() == original.size() - (modern ? 1 : 0), "Unexpected Tab filter result");
        Object tab = method(hud.getClass(), "func_175181_h").invoke(hud);
        method(tab.getClass(), "func_175249_a").invoke(tab, 320, board, null);
        require(new ArrayList<>(connected).equals(original), "Tab rendering changed the connection's player map");
    }

    private static void verifyPreset(Class<?> minecraft, Object client, Object options) throws Exception {
        Class<?> screen = Class.forName("net.minecraft.client.gui.GuiScreen");
        Object menu = Class.forName("net.minecraft.client.gui.GuiOptions")
                .getConstructor(screen, options.getClass()).newInstance(null, options);
        minecraft.getMethod("func_147108_a", screen).invoke(client, menu);
        Field current = minecraft.getField("field_71462_r");
        Field jump = field(options, "field_189989_R");
        Field attackIndicator = field(options, "field_186716_M");
        click(screen, menu, -1);
        require(current.get(client).getClass().getSimpleName().equals("GuiYesNo"), "Missing preset confirmation");
        click(screen, current.get(client), 1);
        require(current.get(client) == menu && jump.getBoolean(options) && attackIndicator.getInt(options) == 1,
                "Cancel changed the preset's options");
        click(screen, menu, -1);
        click(screen, current.get(client), 0);
        require(current.get(client) == menu && !jump.getBoolean(options) && attackIndicator.getInt(options) == 0,
                "Accepting the preset did not apply both settings");
        require(field(options, "field_74335_Z").getInt(options) == 3, "Preset changed GUI scale");
    }

    private static void click(Class<?> screen, Object menu, int id) throws Exception {
        for (Object button : (List<?>) field(menu, "field_146292_n").get(menu)) {
            if (field(button, "field_146127_k").getInt(button) == id) {
                int x = field(button, "field_146128_h").getInt(button) + 2;
                int y = field(button, "field_146129_i").getInt(button) + 2;
                Method click = screen.getDeclaredMethod("func_73864_a", int.class, int.class, int.class);
                click.setAccessible(true);
                click.invoke(menu, x, y, 0);
                return;
            }
        }
        throw new AssertionError("Button " + id + " missing from " + menu.getClass().getName());
    }

    private static Method method(Class<?> type, String srg) throws NoSuchMethodException {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(srg)) return method;
        }
        throw new NoSuchMethodException(type.getName() + "." + srg);
    }

    private static Field field(Object instance, String name) throws NoSuchFieldException {
        for (Class<?> type = instance.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Continue through Minecraft's class hierarchy.
            }
        }
        throw new NoSuchFieldException(instance.getClass().getName() + "." + name);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void finish(String result) {
        try {
            Files.write(Paths.get(System.getProperty("hyt.smoke.result")), result.getBytes(StandardCharsets.UTF_8));
            System.out.println("[hyt-smoke] " + result);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
