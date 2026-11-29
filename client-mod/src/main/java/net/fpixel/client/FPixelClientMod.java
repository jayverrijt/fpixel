package net.fpixel.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fpixel.client.modifiers.LocalModifierManager;
import net.fpixel.client.ui.ExploreModifiersScreen;
import net.fpixel.client.web.LocalBridgeServer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FPixelClientMod implements ModInitializer, ClientModInitializer {
    public static final String MOD_ID = "fpixel-client-mod";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static LocalModifierManager modifierManager;
    private static LocalBridgeServer bridgeServer;
    private static KeyMapping openModifiersKey;

    @Override
    public void onInitialize() {
        String portalUrl = System.getProperty("fpixel.portalUrl", "https://mc.fpixel.nl");
        modifierManager = new LocalModifierManager(LOGGER, FabricLoader.getInstance().getGameDir(), portalUrl);
        bridgeServer = new LocalBridgeServer(LOGGER, modifierManager);
        bridgeServer.start();

        ServerLifecycleEvents.SERVER_STARTED.register(server -> modifierManager.onServerStarted(server));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> modifierManager.onServerStopping());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                modifierManager.dispatchPlayerJoin(handler.getPlayer()));

        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (world instanceof ServerLevel sw && player instanceof ServerPlayer sp) {
                return !modifierManager.dispatchBlockBreak(sp, sw, pos);
            }
            return true;
        });

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world instanceof ServerLevel sw && player instanceof ServerPlayer sp) {
                boolean cancel = modifierManager.dispatchInteract(sp, "RIGHT_CLICK_BLOCK", hitResult.getBlockPos(), sw, sp.getItemInHand(hand));
                return cancel ? InteractionResult.FAIL : InteractionResult.PASS;
            }
            return InteractionResult.PASS;
        });

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world instanceof ServerLevel sw && player instanceof ServerPlayer sp) {
                boolean cancel = modifierManager.dispatchInteract(sp, "RIGHT_CLICK_AIR", null, sw, sp.getItemInHand(hand));
                return cancel ? InteractionResult.FAIL : InteractionResult.PASS;
            }
            return InteractionResult.PASS;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("frun")
                    .executes(ctx -> {
                        ServerPlayer sp = ctx.getSource().getPlayer();
                        if (sp != null) {
                            sp.sendSystemMessage(Component.literal("§6§l━━━━━━━━ FPixel /frun Help ━━━━━━━━"));
                            sp.sendSystemMessage(Component.literal("§e/frun fill <startY> <endY> [blok] [all|safe|oneside] §7- Vul chunklagen (Y verplicht)"));
                            sp.sendSystemMessage(Component.literal("§e/frun empty [startY endY] [all|liquid] §7- Leeg chunk (zonder Y = hele chunk)"));
                            sp.sendSystemMessage(Component.literal("§e/frun undo §7- Maak laatste fill/empty ongedaan"));
                        }
                        return 1;
                    })
                    .then(Commands.argument("sub", StringArgumentType.word())
                            .executes(ctx -> {
                                ServerPlayer sp = ctx.getSource().getPlayer();
                                if (sp != null) {
                                    modifierManager.dispatchCommand(sp, StringArgumentType.getString(ctx, "sub"), new String[0]);
                                }
                                return 1;
                            })
                            .then(Commands.argument("args", StringArgumentType.greedyString())
                                    .executes(ctx -> {
                                        ServerPlayer sp = ctx.getSource().getPlayer();
                                        if (sp != null) {
                                            String[] args = StringArgumentType.getString(ctx, "args").split("\\s+");
                                            modifierManager.dispatchCommand(sp, StringArgumentType.getString(ctx, "sub"), args);
                                        }
                                        return 1;
                                    }))));
        });
    }

    @Override
    public void onInitializeClient() {
        openModifiersKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fpixel.explore_modifiers",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_M,
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("fpixel", "modifiers"))
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openModifiersKey.consumeClick()) {
                client.setScreenAndShow(new ExploreModifiersScreen(null, modifierManager, bridgeServer));
            }
        });

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof OptionsScreen) {
                Screens.getWidgets(screen).add(Button.builder(
                        Component.literal("FPixel Modifiers"),
                        btn -> client.setScreenAndShow(new ExploreModifiersScreen(screen, modifierManager, bridgeServer))
                ).bounds(scaledWidth / 2 - 155, 6, 150, 20).build());
            }
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                modifierManager.dispatchClientJoin());

        // Only /fpixelclient is registered client-side so /frun is ALWAYS sent to the server (FPixel or Singleplayer)!
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommands.literal("fpixelclient")
                    .then(ClientCommands.argument("sub", StringArgumentType.word())
                            .executes(ctx -> {
                                modifierManager.dispatchClientCommand(StringArgumentType.getString(ctx, "sub"), new String[0]);
                                return 1;
                            })
                            .then(ClientCommands.argument("args", StringArgumentType.greedyString())
                                    .executes(ctx -> {
                                        String[] args = StringArgumentType.getString(ctx, "args").split("\\s+");
                                        modifierManager.dispatchClientCommand(StringArgumentType.getString(ctx, "sub"), args);
                                        return 1;
                                    }))));
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (bridgeServer != null) bridgeServer.stop();
            if (modifierManager != null) modifierManager.shutdown();
        });
    }
}
