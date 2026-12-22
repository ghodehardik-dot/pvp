package dev.pvptrainer;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class PvpTrainer implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("pvptrainer");

    @Override
    public void onInitialize() {
        try { Config.load(); } catch (Exception e) { LOG.error("Bad config", e); }

        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> dispatcher.register(
            Commands.literal("pvptrain")
                .then(Commands.literal("start")
                    .executes(c -> start(c, "sword_timing", null, null))
                    .then(Commands.argument("drill", StringArgumentType.word())
                        .executes(c -> start(c, arg(c, "drill"), null, null))
                        .then(Commands.argument("difficulty", StringArgumentType.word())
                            .executes(c -> start(c, arg(c, "drill"), arg(c, "difficulty"), null))
                            .then(Commands.argument("kit", StringArgumentType.word())
                                .executes(c -> start(c, arg(c, "drill"), arg(c, "difficulty"), arg(c, "kit")))))))
                .then(Commands.literal("stop").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    if (Session.current != null) Session.current.stop(true);
                    else Session.restore(p);
                    return 1;
                }))));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Session s = Session.current;
            if (s != null) s.tick();
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (Session.current != null && player instanceof ServerPlayer p && p == Session.current.player()) {
                Session.current.beforeAttack(p);
            }
            return InteractionResult.PASS;
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (Session.current != null) Session.current.damaged(entity, source, base, taken, blocked);
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) ->
                Session.current == null || Session.current.allowDeath(entity, source, amount));

        // After a crash or a quit mid-round, the snapshot is still on disk.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> {
            if (Session.current == null) Session.restore(handler.player);
        }));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (Session.current != null) Session.current.stop(false);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            Session.current = null;
            Live.active = false;
        });
    }

    private static String arg(CommandContext<CommandSourceStack> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    private static int start(CommandContext<CommandSourceStack> c, String drill, String difficulty, String kit)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        try {
            Session.start(p, drill, difficulty, kit);
        } catch (Exception e) {
            LOG.error("Could not start {}", drill, e);
            p.sendSystemMessage(Component.literal("[PvP] Could not start: " + e.getMessage()));
        }
        return 1;
    }
}
