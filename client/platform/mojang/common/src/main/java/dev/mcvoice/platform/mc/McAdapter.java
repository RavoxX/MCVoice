package dev.mcvoice.platform.mc;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;
//#if MC < 1.20
import org.lwjgl.glfw.GLFW;
//#endif

import dev.mcvoice.client.platform.AudioAdapter;
import dev.mcvoice.client.platform.GuiAdapter;
import dev.mcvoice.client.platform.InputAdapter;
import dev.mcvoice.client.platform.LocalPlayerState;
import dev.mcvoice.client.platform.MinecraftAdapter;
import dev.mcvoice.client.platform.NetworkDetectionAdapter;
import dev.mcvoice.client.platform.SessionAuthenticator;
import dev.mcvoice.client.platform.SimpleVoiceChatAdapter;
import dev.mcvoice.client.platform.WorldAdapter;
import dev.mcvoice.client.platform.ui.UiScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;

/**
 * MinecraftAdapter for Mojang-named Minecraft (official mappings, 1.14.4+), shared by
 * the Fabric and Forge entry points of this family. Only this package touches
 * Minecraft classes; everything else lives in the version-independent core.
 */
public final class McAdapter implements MinecraftAdapter {
    //#if MC >= 1.21.9
    public static final KeyMapping.Category CATEGORY =
        KeyMapping.Category.register(McIds.id("mcvoice", "voice"));
    //#else
    public static final String CATEGORY = "key.categories.mcvoice.voice";
    //#endif

    private final String mcVersion;
    private final String loader;
    private final File configDir;
    private final Map<InputAdapter.Action, KeyMapping> keys = new EnumMap<InputAdapter.Action, KeyMapping>(InputAdapter.Action.class);
    private volatile SimpleVoiceChatAdapter svc;

    public McAdapter(String mcVersion, String loader, File configDir) {
        this.mcVersion = mcVersion;
        this.loader = loader;
        this.configDir = configDir;
        //#if MC >= 1.20
        int unboundKey = InputConstants.UNKNOWN.getValue();
        keys.put(InputAdapter.Action.PUSH_TO_TALK, key("push_to_talk", unboundKey));
        keys.put(InputAdapter.Action.WHISPER, key("whisper", unboundKey));
        keys.put(InputAdapter.Action.TOGGLE_MUTE, key("toggle_mute", InputConstants.KEY_M));
        keys.put(InputAdapter.Action.TOGGLE_DEAFEN, key("toggle_deafen", InputConstants.KEY_N));
        //#if MC < 1.21.6
        keys.put(InputAdapter.Action.OPEN_GROUPS, key("open_groups", InputConstants.KEY_G));
        //#endif
        //#else
        int unboundKey = GLFW.GLFW_KEY_UNKNOWN;
        keys.put(InputAdapter.Action.PUSH_TO_TALK, key("push_to_talk", unboundKey));
        keys.put(InputAdapter.Action.WHISPER, key("whisper", unboundKey));
        keys.put(InputAdapter.Action.TOGGLE_MUTE, key("toggle_mute", GLFW.GLFW_KEY_M));
        keys.put(InputAdapter.Action.TOGGLE_DEAFEN, key("toggle_deafen", GLFW.GLFW_KEY_N));
        keys.put(InputAdapter.Action.OPEN_GROUPS, key("open_groups", GLFW.GLFW_KEY_G));
        //#endif
        //#if MC >= 1.20
        keys.put(InputAdapter.Action.OPEN_MENU, key("open_menu", InputConstants.KEY_V));
        keys.put(InputAdapter.Action.TOGGLE_ICONS, key("toggle_icons", InputConstants.KEY_H));
        //#else
        keys.put(InputAdapter.Action.OPEN_MENU, key("open_menu", GLFW.GLFW_KEY_V));
        keys.put(InputAdapter.Action.TOGGLE_ICONS, key("toggle_icons", GLFW.GLFW_KEY_H));
        //#endif
        //#if MC >= 1.21.6
        keys.put(InputAdapter.Action.OPEN_GROUPS, key("open_groups", unboundKey));
        //#endif
        keys.put(InputAdapter.Action.OPEN_SETTINGS, key("open_settings", unboundKey));
        keys.put(InputAdapter.Action.OPEN_DEBUG, key("open_status", unboundKey));
    }

    private static KeyMapping key(String name, int code) {
        //#if MC >= 26.3
        return new KeyMapping("key.mcvoice." + name, code, CATEGORY) {
            @Override
            public void setKey(InputConstants.Key key) {
                super.setKey(safeKey(key));
            }
            //#if FORGE
            @Override
            public void setKeyModifierAndCode(net.minecraftforge.client.settings.KeyModifier modifier, InputConstants.Key key) {
                // Forge's options loader assigns the field directly through this separate setter.
                super.setKeyModifierAndCode(modifier, safeKey(key));
            }
            //#endif
        };
        //#else
        return new KeyMapping("key.mcvoice." + name, code, CATEGORY);
        //#endif
    }

    //#if MC >= 26.3
    private static InputConstants.Key safeKey(InputConstants.Key key) {
        // 0.1.5 can leave key.keyboard.-1 in options.txt. SDL indexes must be non-negative.
        return key.getType() == InputConstants.Type.KEYBOARD && key.getValue() < 0 ? InputConstants.UNKNOWN : key;
    }
    //#endif

    /** Key mappings the loader must register. */
    public Iterable<KeyMapping> keyMappings() {
        return keys.values();
    }

    public void setSimpleVoiceChat(SimpleVoiceChatAdapter a) {
        svc = a;
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    @Override
    public String minecraftVersion() {
        return mcVersion;
    }

    @Override
    public String loader() {
        return loader;
    }

    @Override
    public File configDirectory() {
        return configDir;
    }

    @Override
    public boolean readLocalPlayer(LocalPlayerState out) {
        LocalPlayer p = mc().player;
        if (p == null || mc().level == null) {
            return false;
        }
        out.uuid = p.getUUID();
        out.name = p.getName().getString();
        out.entityId = p.getId();
        out.playerIdentity = p;
        //#if MC >= 1.15
        out.x = p.getX();
        out.y = p.getEyeY();
        out.z = p.getZ();
        //#else
        out.x = p.x;
        out.y = p.y + p.getEyeHeight();
        out.z = p.z;
        //#endif
        //#if MC >= 1.17
        out.yaw = p.getYRot();
        out.pitch = p.getXRot();
        //#else
        out.yaw = p.yRot;
        out.pitch = p.xRot;
        //#endif
        return true;
    }

    @Override
    public WorldAdapter world() {
        final ClientLevel level = mc().level;
        if (level == null) {
            return null;
        }
        return new WorldAdapter() {
            @Override
            public String dimensionId() {
                //#if MC >= 1.21.11
                return level.dimension().identifier().toString();
                //#elif MC >= 1.16
                return level.dimension().location().toString();
                //#else
                return String.valueOf(net.minecraft.world.level.dimension.DimensionType.getName(level.getDimension().getType()));
                //#endif
            }

            @Override
            public Object identity() {
                return level;
            }

            @Override
            public void forEachPlayer(PlayerVisitor v) {
                List<AbstractClientPlayer> players = level.players();
                for (int i = 0; i < players.size(); i++) {
                    AbstractClientPlayer p = players.get(i);
                    //#if MC >= 1.17
                    boolean gone = p.isRemoved();
                    //#else
                    boolean gone = p.removed;
                    //#endif
                    if (!gone) {
                        //#if MC >= 1.15
                        v.visit(p.getUUID(), p.getName().getString(), p.getX(), p.getEyeY(), p.getZ());
                        //#else
                        v.visit(p.getUUID(), p.getName().getString(), p.x, p.y + p.getEyeHeight(), p.z);
                        //#endif
                    }
                }
            }
        };
    }

    private final NetworkDetectionAdapter network = new NetworkDetectionAdapter() {
        @Override
        public boolean isMultiplayer() {
            return mc().getConnection() != null && !mc().isLocalServer();
        }

        @Override
        public String serverAddress() {
            ServerData d = mc().getCurrentServer();
            return d == null ? null : d.ip;
        }

        @Override
        public String serverBrand() {
            //#if MC >= 1.20.2
            ClientPacketListener c = mc().getConnection();
            return c == null ? null : c.serverBrand();
            //#else
            LocalPlayer p = mc().player;
            return p == null ? null : p.getServerBrand();
            //#endif
        }

        @Override
        public InetSocketAddress remoteAddress() {
            ClientPacketListener c = mc().getConnection();
            if (c == null) {
                return null;
            }
            SocketAddress a = c.getConnection().getRemoteAddress();
            return a instanceof InetSocketAddress ? (InetSocketAddress) a : null;
        }
    };

    @Override
    public NetworkDetectionAdapter network() {
        return network;
    }

    @Override
    public SimpleVoiceChatAdapter simpleVoiceChat() {
        return svc;
    }

    private final SessionAuthenticator session = new SessionAuthenticator() {
        @Override
        public UUID uuid() {
            //#if MC >= 1.20.2
            return mc().getUser().getProfileId();
            //#else
            return mc().getUser().getGameProfile().getId();
            //#endif
        }

        @Override
        public String username() {
            return mc().getUser().getName();
        }

        @Override
        public boolean canJoinServers() {
            String t = mc().getUser().getAccessToken();
            return t != null && t.length() > 16;
        }

        @Override
        public void joinServer(String serverId) throws Exception {
            User u = mc().getUser();
            // The access token only goes to Mojang's session server, exactly like joining an online-mode server.
            //#if MC >= 1.21.9
            mc().services().sessionService().joinServer(u.getProfileId(), u.getAccessToken(), serverId);
            //#elif MC >= 1.20.2
            mc().getMinecraftSessionService().joinServer(u.getProfileId(), u.getAccessToken(), serverId);
            //#else
            mc().getMinecraftSessionService().joinServer(u.getGameProfile(), u.getAccessToken(), serverId);
            //#endif
        }
    };

    @Override
    public SessionAuthenticator session() {
        return session;
    }

    private final InputAdapter input = new InputAdapter() {
        @Override
        public boolean isDown(Action a) {
            KeyMapping k = keys.get(a);
            return k != null && k.isDown();
        }

        @Override
        public boolean consumePress(Action a) {
            KeyMapping k = keys.get(a);
            return k != null && k.consumeClick();
        }

        @Override
        public String keyName(Action a) {
            KeyMapping k = keys.get(a);
            //#if MC >= 1.16
            return k == null ? "?" : k.getTranslatedKeyMessage().getString();
            //#else
            return k == null ? "?" : k.getTranslatedKeyMessage();
            //#endif
        }

        @Override public boolean isBound(Action a) { return keys.get(a) != null && !keys.get(a).isUnbound(); }
        @Override public boolean bindKey(Action a, int code, boolean mouse) {
            KeyMapping k = keys.get(a);
            if (k == null) return false;
            //#if FORGE
            //#if MC >= 26.3
            k.setKeyModifierAndCode(net.minecraftforge.client.settings.KeyModifier.NONE,
                !mouse && code < 0 ? InputConstants.UNKNOWN : (mouse ? InputConstants.Type.MOUSE : InputConstants.Type.KEYBOARD).getOrCreate(code));
            //#else
            k.setKeyModifierAndCode(net.minecraftforge.client.settings.KeyModifier.NONE,
                !mouse && code < 0 ? InputConstants.UNKNOWN : (mouse ? InputConstants.Type.MOUSE : InputConstants.Type.KEYSYM).getOrCreate(code));
            //#endif
            //#else
            if (!mouse && code < 0) k.setKey(InputConstants.UNKNOWN);
            else if (mouse) k.setKey(InputConstants.Type.MOUSE.getOrCreate(code));
            else {
                //#if MC >= 26.3
                k.setKey(InputConstants.Type.KEYBOARD.getOrCreate(code));
                //#else
                k.setKey(InputConstants.Type.KEYSYM.getOrCreate(code));
                //#endif
            }
            //#endif
            KeyMapping.resetMapping(); mc().options.save(); return true;
        }
        @Override public void migrateControls() {
            if (legacyDefault(Action.PUSH_TO_TALK, "key.keyboard.v")) bindKey(Action.PUSH_TO_TALK, -1, false);
            if (legacyDefault(Action.WHISPER, "key.keyboard.b")) bindKey(Action.WHISPER, -1, false);
            //#if MC >= 1.21.6
            if (legacyDefault(Action.OPEN_GROUPS, "key.keyboard.g")) bindKey(Action.OPEN_GROUPS, -1, false);
            //#endif
            for (Action action : new Action[]{Action.OPEN_MENU, Action.TOGGLE_ICONS}) {
                KeyMapping k = keys.get(action);
                for (KeyMapping other : keys.values()) if (other != k && !k.isUnbound() && k.same(other)) {
                    bindKey(action, -1, false); break;
                }
            }
        }
        private boolean legacyDefault(Action action, String value) {
            KeyMapping k = keys.get(action);
            //#if FORGE
            if (k.getKeyModifier() != net.minecraftforge.client.settings.KeyModifier.NONE) return false;
            //#endif
            return value.equals(k.saveString());
        }
    };

    @Override
    public InputAdapter input() {
        return input;
    }

    private final GuiAdapter gui = new GuiAdapter() {
        @Override
        public void open(UiScreen screen) {
            ScreenHost.open(new McScreen(screen));
        }

        @Override
        public void close() {
            if (ScreenHost.current() instanceof McScreen) {
                ScreenHost.open(null);
            }
        }

        @Override
        public boolean isOurScreenOpen() {
            return ScreenHost.current() instanceof McScreen;
        }

        @Override
        public boolean isAnyScreenOpen() {
            return ScreenHost.current() != null;
        }

        @Override
        public int[] chatPointer() {
            if (!(ScreenHost.current() instanceof net.minecraft.client.gui.screens.ChatScreen)) {
                return null;
            }
            Minecraft m = mc();
            //#if MC >= 26.4
            int buttons = org.lwjgl.sdl.SDLMouse.SDL_GetMouseState(null, null);
            return new int[] {(int) m.mouseHandler.getScaledXPos(m.getWindow()),
                (int) m.mouseHandler.getScaledYPos(m.getWindow()),
                (buttons & org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LMASK) != 0 ? 1 : 0};
            //#else
            // window pixels -> GUI coordinates, as Minecraft itself converts mouse input
            //#if MC >= 1.15
            double sx = (double) m.getWindow().getGuiScaledWidth() / Math.max(1, m.getWindow().getScreenWidth());
            double sy = (double) m.getWindow().getGuiScaledHeight() / Math.max(1, m.getWindow().getScreenHeight());
            //#else
            double sx = (double) m.window.getGuiScaledWidth() / Math.max(1, m.window.getScreenWidth());
            double sy = (double) m.window.getGuiScaledHeight() / Math.max(1, m.window.getScreenHeight());
            //#endif
            return new int[] {(int) (m.mouseHandler.xpos() * sx), (int) (m.mouseHandler.ypos() * sy),
                m.mouseHandler.isLeftPressed() ? 1 : 0};
            //#endif
        }
    };

    @Override
    public GuiAdapter gui() {
        return gui;
    }

    @Override
    public AudioAdapter audio() {
        return null; // Java Sound backend from the core
    }
}
