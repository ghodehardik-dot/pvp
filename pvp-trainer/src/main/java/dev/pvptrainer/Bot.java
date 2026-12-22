package dev.pvptrainer;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;
import java.util.UUID;

/**
 * A server-side player with no client, so attack cooldown, shields, eating and damage use player rules.
 * It only ever controls itself, never the person playing.
 */
public final class Bot extends ServerPlayer {
    private final Random random = new Random();
    private final Deque<Vec3> seen = new ArrayDeque<>();
    public Config.BotSettings settings = new Config.BotSettings();
    public String mode = "";
    public ServerPlayer target;
    private Vec3 knockback;
    private int age, strafeDir = 1, shieldTicks, nextClick;
    private boolean eating;

    public Bot(ServerLevel level) {
        super(level.getServer(), level, new GameProfile(UUID.randomUUID(), "TrainerBot"), ClientInformation.createDefault());
        this.connection = new Listener(this);
    }

    /** Without this a server player waits for a client to move it. */
    @Override
    public boolean isClientAuthoritative() { return false; }

    @Override
    public void tick() {
        age++;
        if (knockback != null) { setDeltaMovement(knockback); knockback = null; }
        if (target != null && target.isAlive()) think();
        super.tick();
        doTick();
    }

    private void think() {
        seen.addLast(target.getEyePosition());
        while (seen.size() > Math.max(1, settings.reactionTicks)) seen.removeFirst();
        Vec3 aim = seen.peekFirst();
        Vec3 delta = aim.subtract(getEyePosition());
        double flat = Math.hypot(delta.x, delta.z);
        float yaw = (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90 + random.nextGaussian() * settings.aimErrorDeg);
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, flat));
        setYRot(yaw);
        setYHeadRot(yaw);
        setXRot(pitch);

        double dist = distanceTo(target);
        boolean moves = settings.moves && !mode.equals("shield");
        zza = !moves ? 0 : dist > 2.8 ? 1 : dist < 1.8 ? -0.5f : 0;
        if (age % 20 == 0 && random.nextBoolean()) strafeDir = -strafeDir;
        xxa = moves && settings.strafe && dist < 5 ? strafeDir : 0;
        setSprinting(moves && dist > 4);
        setJumping(horizontalCollision && onGround());

        if (mode.equals("shield")) { raiseShield(true); return; }
        if (mode.equals("bait")) {
            // block when the player gets close, then drop the shield: that gap is the opening
            if (shieldTicks == 0 && dist < 3.5 && age % 40 == 0) shieldTicks = 20;
            if (shieldTicks > 0) {
                shieldTicks--;
                raiseShield(shieldTicks > 0);
                if (shieldTicks == 0) Live.cueNanos = System.nanoTime();
            }
            return;
        }
        if (heal()) return;

        boolean attacker = mode.equals("attack") || settings.cps > 0;
        if (shieldTicks > 0) { raiseShield(--shieldTicks > 0); return; }
        if (age % 30 == 0 && dist < 4 && random.nextDouble() < settings.shieldChance) shieldTicks = 15;

        if (!attacker || --nextClick > 0) return;
        double cps = settings.cps > 0 ? settings.cps : 1;
        nextClick = (int) Math.max(1, Math.round(20 / cps));
        // same reach and charge the game gives any player
        boolean inReach = target.getBoundingBox().distanceToSqr(getEyePosition())
                <= entityInteractionRange() * entityInteractionRange();
        if (inReach && hasLineOfSight(target) && getAttackStrengthScale(0.5f) >= settings.minCharge) {
            attack(target);
            swing(InteractionHand.MAIN_HAND);
            Live.cueNanos = System.nanoTime();
        }
    }

    private void raiseShield(boolean up) {
        ItemStack off = getOffhandItem();
        if (off.isEmpty() || getCooldowns().isOnCooldown(off)) return;
        if (up && !isUsingItem()) startUsingItem(InteractionHand.OFF_HAND);
        else if (!up && isUsingItem()) stopUsingItem();
    }

    /** Eats a golden apple from hotbar slot 1 at low health. */
    private boolean heal() {
        if (eating) {
            if (isUsingItem()) return true;
            eating = false;
            getInventory().setSelectedSlot(0);
        }
        if (!settings.heals || getHealth() > 8 || !getInventory().getItem(1).has(net.minecraft.core.component.DataComponents.FOOD)) return false;
        stopUsingItem();
        getInventory().setSelectedSlot(1);
        startUsingItem(InteractionHand.MAIN_HAND);
        eating = true;
        return true;
    }

    /** Knockback arrives as a velocity packet for this player; apply it on the next tick. */
    private static final class Listener extends ServerGamePacketListenerImpl {
        private final Bot bot;

        Listener(Bot bot) {
                 super(bot.level().getServer(), new net.minecraft.network.Connection(PacketFlow.CLIENTBOUND) {}, bot,
                    CommonListenerCookie.createInitial(bot.getGameProfile(), false));
            this.bot = bot;
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener callbacks) {
            if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == bot.getId()) {
                bot.knockback = motion.movement();
            }
        }
    }
}
