package com.example.gorillaescape;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public class GorillaEscapeMod implements ModInitializer {
    public static final GorillaGameManager GAME = new GorillaGameManager();

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(GAME::tick);

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(CommandManager.literal("gorilla")
                    .then(CommandManager.literal("map")
                            .executes(ctx -> {
                                ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                GAME.buildRandomMap(player.getServerWorld(), player.getBlockPos(), player);
                                return 1;
                            })
                            .then(CommandManager.argument("name", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        builder.suggest("jungle");
                                        builder.suggest("snow");
                                        builder.suggest("ruins");
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                        String mapName = StringArgumentType.getString(ctx, "name");
                                        GAME.buildSpecificMap(player.getServerWorld(), player.getBlockPos(), mapName, player);
                                        return 1;
                                    })))
                    .then(CommandManager.literal("start")
                            .executes(ctx -> {
                                ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                GAME.startRound(ctx.getSource().getServer(), "classic", player);
                                return 1;
                            })
                            .then(CommandManager.argument("mode", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        builder.suggest("classic");
                                        builder.suggest("infection");
                                        builder.suggest("blitz");
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                        String mode = StringArgumentType.getString(ctx, "mode");
                                        GAME.startRound(ctx.getSource().getServer(), mode, player);
                                        return 1;
                                    })))
                    .then(CommandManager.literal("stop")
                            .executes(ctx -> {
                                GAME.stopRound(ctx.getSource().getServer(), true);
                                return 1;
                            }))
                    .then(CommandManager.literal("board")
                            .executes(ctx -> {
                                ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                GAME.placeBoard(player.getServerWorld(), player.getBlockPos());
                                player.sendMessage(Text.literal("✔ Postawiono tablice wyników i ról przed Tobą!").formatted(Formatting.GOLD), false);
                                return 1;
                            }))
                    .then(CommandManager.literal("cosmetic")
                            .then(CommandManager.argument("style", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        builder.suggest("none");
                                        builder.suggest("crown");
                                        builder.suggest("santa");
                                        builder.suggest("horns");
                                        builder.suggest("halo");
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                        String style = StringArgumentType.getString(ctx, "style");
                                        GAME.setCosmetic(player, style);
                                        return 1;
                                    })))
                    .then(CommandManager.literal("friend")
                            .then(CommandManager.literal("add")
                                    .then(CommandManager.argument("nick", StringArgumentType.word())
                                            .executes(ctx -> {
                                                ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                                String nick = StringArgumentType.getString(ctx, "nick");
                                                GAME.addFriend(player, nick);
                                                return 1;
                                            })))
                            .then(CommandManager.literal("list")
                                    .executes(ctx -> {
                                        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                        GAME.listFriends(player);
                                        return 1;
                                    })))
            );
        });
    }
}
