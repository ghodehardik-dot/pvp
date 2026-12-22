package dev.pvptrainer;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/** Menu key, HUD and input timing. It reads input and never produces any. */
public final class TrainerClient implements ClientModInitializer {
    private static boolean training() {
        return Live.active && Minecraft.getInstance().hasSingleplayerServer();
    }

    @Override
    public void onInitializeClient() {
        KeyMapping menu = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.pvptrainer.menu",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menu.consumeClick()) {
                if (client.hasSingleplayerServer()) client.gui.setScreen(new TrainerScreen());
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("pvptrainer", "hud"), (graphics, delta) -> hud(graphics));

        ClientPreAttackCallback.EVENT.register((client, player, clicks) -> {
            if (training() && clicks > 0) Live.swings.add(new double[]{player.getAttackStrengthScale(0.5f), System.nanoTime()});
            return false; // never cancel or add an attack
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide()) cartStep(player.getItemInHand(hand), false);
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide()) cartStep(player.getItemInHand(hand), true);
            return InteractionResult.PASS;
        });
    }

    private static void cartStep(ItemStack stack, boolean inAir) {
        if (!training()) return;
        String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        int step = inAir ? (item.equals("bow") ? 4 : 0)
                : item.equals("rail") ? 1 : item.equals("tnt_minecart") ? 2 : item.equals("flint_and_steel") ? 3 : 0;
        if (step != 0) Live.cartSteps.add(new long[]{step, System.nanoTime()});
    }

    private static void hud(GuiGraphicsExtractor g) {
        Minecraft client = Minecraft.getInstance();
        if (!training() || client.player == null) return;
        String[] lines = {
            Live.title + "  " + Live.progress,
            "Charge " + Math.round(client.player.getAttackStrengthScale(0.5f) * 100) + "%",
            "Distance " + (Live.distance < 0 ? "-" : String.valueOf(Math.round(Live.distance * 10) / 10.0)),
            "Combo " + Live.combo + "  Last " + Live.lastHit,
            Live.tip
        };
        int y = 6;
        for (String line : lines) {
            g.text(client.font, line, 6, y, 0xFFFFFFFF, true);
            y += 11;
        }
    }
}
