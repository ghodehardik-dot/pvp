package dev.pvptrainer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One drill round. Everything here runs on the server thread. */
public final class Session {
    private static final String ARENA = "pvptrainer:arena";
    static Session current;

    private final MinecraftServer server;
    private final UUID playerId;
    private final Scoring.Drill drill;
    private final Scoring.Stats stats = new Scoring.Stats();
    private final String difficulty, kit;
    private Bot bot;
    private static final int BUILD_AT = 40; // ticks to wait for arena chunks to load
    private int age, resetIn = -1, lastHitAge = -100;
    private double lastX, lastZ;
    private final double[] speeds = new double[10];
    private double snapCharge = 1, snapFall;
    private int snapAge = -1;
    private boolean snapSprint;
    // fall tracking
    private boolean wasAirborne;
    private double airFall, fallDamage;
    // shield disable and cart state
    private boolean shieldWasDown = true;
    private long disabledNanos, railNanos, cartNanos;
    private boolean cartSeen, arrowFired;

    private Session(ServerPlayer player, Scoring.Drill drill, String difficulty, String kit) {
        this.server = player.level().getServer();
        this.playerId = player.getUUID();
        this.drill = drill;
        this.difficulty = difficulty;
        this.kit = kit;
        this.stats.drill = drill.id;
    }

    public static boolean allowed(MinecraftServer server) {
        return !server.isDedicatedServer() && !server.isPublished();
    }

    ServerPlayer player() { return server.getPlayerList().getPlayer(playerId); }

    private void run(String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private void inArena(String command) { run("execute in " + ARENA + " run " + command); }

    private static void say(ServerPlayer p, String text) { p.sendSystemMessage(Component.literal("[PvP] " + text)); }

    // ---- start / stop ----

    public static void start(ServerPlayer p, String drillId, String difficulty, String kit) throws IOException {
        if (!allowed(p.level().getServer())) { say(p, "Training is singleplayer only."); return; }
        Config.load();
        Scoring.Drill d = Config.drill(drillId);
        if (d == null) { say(p, "Unknown drill: " + drillId); return; }
        String diff = difficulty == null ? d.difficulty : difficulty;
        String k = kit == null ? d.kit : kit;
        if (!Config.bots.containsKey(diff) || !Config.kits.containsKey(k)) { say(p, "Unknown difficulty or kit."); return; }
        if (current != null) current.stop(false);
        MinecraftServer server = p.level().getServer();
        restore(p); // finish any unrestored round first
        if (Files.exists(snapshotFile(server))) { say(p, "An earlier inventory snapshot could not be restored, so nothing was changed."); return; }
        saveSnapshot(p);
        Session s = new Session(p, d, diff, k);
        s.setUp(p);
        current = s;
        say(p, d.name + ": " + d.goal + " (" + d.target + " of " + d.attempts + ")");
    }

    private void setUp(ServerPlayer p) {
        Live.reset();
        String name = p.getGameProfile().name();
        inArena("forceload add -32 -32 32 32");
        run("gamemode spectator " + name); // no falling while the floor does not exist yet
        inArena("tp " + name + " 0.5 112 -8 0 30");
        say(p, "Building the arena...");
    }

    private void build(ServerPlayer p) {
        String name = p.getGameProfile().name();
        inArena("kill @e[type=!player,distance=0..,x=0,y=100,z=0]");
        inArena("fill -25 99 -25 25 99 25 smooth_stone");
        // /fill has a block limit, so clear in slices
        for (int y = 100; y <= 130; y += 10) inArena("fill -25 " + y + " -25 25 " + Math.min(y + 9, 130) + " 25 air");
        inArena("fill -26 100 -26 26 104 -26 barrier");
        inArena("fill -26 100 26 26 104 26 barrier");
        inArena("fill -26 100 -26 -26 104 26 barrier");
        inArena("fill 26 100 -26 26 104 26 barrier");
        if (drill.module.equals("mace")) {
            inArena("fill -2 108 -8 2 108 -4 smooth_stone"); // ledge
        }
        run("gamemode survival " + name);
        run("clear " + name);
        place(p);
        bot = new Bot((ServerLevel) p.level());
        bot.settings = Config.bots.get(difficulty);
        bot.mode = drill.botMode;
        bot.target = p;
        bot.snapTo(0.5, 100, 2.5, 180, 0);
        p.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(bot)));
        ((ServerLevel) p.level()).addNewPlayer(bot);
        equip(name, Config.kits.get(kit));
        // the bot uses the same kit; bait and shield drills need it to carry a shield
        equip(bot.getStringUUID(), Config.kits.get(kit));
        if (!drill.botMode.isEmpty()) run("item replace entity " + bot.getStringUUID() + " weapon.offhand with shield");
        if (drill.metric.equals("blocks")) run("item replace entity " + bot.getStringUUID() + " hotbar.0 with wooden_sword");
        heal(name);
        Live.title = drill.name;
        Live.tip = drill.tip;
        Live.progress = "0/" + drill.target;
        Live.active = true;
    }

    private void equip(String who, List<String> lines) {
        for (String line : lines) run("item replace entity " + who + " " + line);
    }

    private void heal(String who) {
        run("effect give " + who + " instant_health 1 10 true");
        run("effect give " + who + " saturation 1 10 true");
    }

    private void place(ServerPlayer p) {
        boolean high = drill.id.equals("mace_basic") || drill.id.equals("mace_land");
        inArena("tp " + p.getGameProfile().name() + (high ? " 0.5 109 -4.5 0 30" : " 0.5 100 -2.5 0 0"));
    }

    void stop(boolean report) {
        ServerPlayer p = player();
        if (report && p != null && stats.attempts + stats.swings > 0) finishReport(p);
        removeBot(p);
        Live.active = false;
        current = null;
        if (p != null && p.isAlive()) restore(p);
    }

    private void removeBot(ServerPlayer p) {
        if (bot == null) return;
        if (p != null) p.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(bot.getUUID())));
        bot.level().removePlayerImmediately(bot, Entity.RemovalReason.DISCARDED);
        bot = null;
    }

    // ---- inventory snapshot, written to disk before anything changes ----

    static Path snapshotFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("pvptrainer-restore.json");
    }

    private static void saveSnapshot(ServerPlayer p) throws IOException {
        var ops = p.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonObject o = new JsonObject();
        o.addProperty("player", p.getStringUUID());
        o.addProperty("dimension", p.level().dimension().identifier().toString());
        o.addProperty("x", p.getX());
        o.addProperty("y", p.getY());
        o.addProperty("z", p.getZ());
        o.addProperty("yaw", p.getYRot());
        o.addProperty("pitch", p.getXRot());
        o.addProperty("gamemode", p.gameMode.getGameModeForPlayer().getName());
        o.addProperty("health", p.getHealth());
        o.addProperty("food", p.getFoodData().getFoodLevel());
        JsonArray items = new JsonArray();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            items.add(ItemStack.OPTIONAL_CODEC.encodeStart(ops, p.getInventory().getItem(i)).getOrThrow());
        }
        o.add("items", items);
        Path file = snapshotFile(p.level().getServer());
        Path tmp = file.resolveSibling("pvptrainer-restore.tmp");
        Files.writeString(tmp, Config.GSON.toJson(o), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE);
    }

    static void restore(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        Path file = snapshotFile(server);
        if (!Files.exists(file)) return;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (!o.get("player").getAsString().equals(p.getStringUUID())) return;
            var ops = p.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            // decode everything first, so a bad entry leaves the file and inventory untouched
            List<ItemStack> stacks = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("items")) stacks.add(ItemStack.OPTIONAL_CODEC.parse(ops, e).getOrThrow());
            for (int i = 0; i < stacks.size(); i++) p.getInventory().setItem(i, stacks.get(i));
            var source = server.createCommandSourceStack().withSuppressedOutput();
            String name = p.getGameProfile().name();
            server.getCommands().performPrefixedCommand(source, "execute in " + o.get("dimension").getAsString() + " run tp " + name
                    + " " + o.get("x").getAsDouble() + " " + o.get("y").getAsDouble() + " " + o.get("z").getAsDouble()
                    + " " + o.get("yaw").getAsFloat() + " " + o.get("pitch").getAsFloat());
            server.getCommands().performPrefixedCommand(source, "gamemode " + o.get("gamemode").getAsString() + " " + name);
            p.setHealth(o.get("health").getAsFloat());
            p.getFoodData().setFoodLevel(o.get("food").getAsInt());
            p.fallDistance = 0;
            p.inventoryMenu.broadcastChanges();
            Files.delete(file);
        } catch (Exception ex) {
            PvpTrainer.LOG.error("Could not restore from {}; the file is kept", file, ex);
            say(p, "Restore failed. Your items are still saved in " + file.getFileName());
        }
    }

    // ---- events ----

    /** Called just before the player's melee attack is applied. */
    void beforeAttack(ServerPlayer p) {
        snapAge = age;
        snapCharge = p.getAttackStrengthScale(0.5f);
        snapFall = p.fallDistance;
        snapSprint = p.isSprinting();
    }

    void damaged(LivingEntity victim, DamageSource source, float base, float taken, boolean blocked) {
        ServerPlayer p = player();
        if (p == null || bot == null) return;
        if (victim == p) {
            Scoring.Event e = new Scoring.Event();
            if (source.getMsgId().equals("fall")) { fallDamage += taken; return; }
            if (source.getEntity() != bot) { stats.taken += taken; return; }
            e.type = "taken";
            e.blocked = blocked;
            stats.taken += taken;
            if (!blocked) Live.combo = 0;
            judge(e);
        } else if (victim == bot && source.getEntity() == p) {
            Scoring.Event e = new Scoring.Event();
            e.weapon = BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()).getPath();
            boolean snap = snapAge == age; // spear attacks skip the attack callback
            e.charge = snap ? snapCharge : 1;
            e.fall = Math.max(snap ? snapFall : p.fallDistance, 0);
            e.sprinting = snap ? snapSprint : p.isSprinting();
            e.distance = p.distanceTo(bot);
            e.speed = java.util.Arrays.stream(speeds).max().orElse(0); // fastest in the last half second
            e.damage = base;
            if (blocked) {
                e.type = "blocked_hit";
                Live.lastHit = "blocked";
                judge(e);
                return;
            }
            e.type = "hit";
            // a critical shows up as more damage than the weapon's attack attribute
            e.crit = !e.weapon.equals("mace") && e.charge > 0.9 && e.fall > 0
                    && base > p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 1.2;
            e.flag = !bot.isBlocking() && Live.cueNanos != 0 && System.nanoTime() - Live.cueNanos < 1_000_000_000L;
            stats.hits++;
            stats.chargeSum += e.charge;
            stats.dealt += taken;
            if (e.crit) stats.crits++;
            Live.combo = age - lastHitAge < 30 ? Live.combo + 1 : 1;
            lastHitAge = age;
            Live.lastHit = e.crit ? "crit" : e.fall >= 1.5 && e.weapon.equals("mace") ? "smash" : e.sprinting ? "sprint" : "normal";
            if (disabledNanos != 0 && e.weapon.endsWith("_sword")) {
                Scoring.Event swap = new Scoring.Event();
                swap.type = "swap";
                swap.millis = (System.nanoTime() - disabledNanos) / 1e6;
                disabledNanos = 0;
                judge(swap);
            }
            judge(e);
        }
    }

    /** Stops a lethal hit so nobody dies or drops items in the arena. */
    boolean allowDeath(LivingEntity victim, DamageSource source, float amount) {
        ServerPlayer p = player();
        if (bot == null || (victim != bot && victim != p)) return true;
        Scoring.Event e = new Scoring.Event();
        e.type = victim == bot ? "win" : "loss";
        if (victim == bot) stats.dealt += amount; else stats.taken += amount;
        victim.setHealth(victim.getMaxHealth());
        if (drill.metric.equals("win")) judge(e);
        else resetIn = 1;
        return false;
    }

    private void judge(Scoring.Event e) {
        if (resetIn >= 0 && (drill.metric.equals("win") || drill.metric.startsWith("cart"))) return;
        Scoring.Verdict v = Scoring.judge(drill, e);
        if (v == null || Scoring.over(drill, stats)) return;
        stats.record(v);
        Live.tip = v.success() ? drill.tip : v.reason();
        Live.progress = stats.successes + "/" + drill.target;
        ServerPlayer p = player();
        if (p != null) say(p, (v.success() ? "Yes: " : "No: ") + v.reason());
        // damage events fire mid-attack, so reset on a later tick; combo drills keep going
        String m = drill.metric;
        if (m.equals("smash") || m.equals("lunge") || m.equals("charge_damage") || m.equals("win") || m.startsWith("cart")) resetIn = 20;
    }

    void tick() {
        age++;
        ServerPlayer p = player();
        if (p == null) return;
        if (!allowed(server) || !p.level().dimension().identifier().toString().equals(ARENA)) { stop(false); return; }
        if (age < BUILD_AT) return;
        if (age == BUILD_AT) { build(p); lastX = p.getX(); lastZ = p.getZ(); return; }
        // the server copy of a player's velocity is unreliable, so measure movement
        speeds[age % speeds.length] = Math.min(Math.hypot(p.getX() - lastX, p.getZ() - lastZ) * 20, 60);
        lastX = p.getX();
        lastZ = p.getZ();
        drainInput(p);
        Live.distance = bot == null ? -1 : p.distanceTo(bot);
        trackFall(p);
        trackShield();
        if (drill.module.equals("cart")) trackCart(p);
        if (Scoring.over(drill, stats)) { stop(true); return; }
        if (resetIn >= 0 && resetIn-- == 0) resetPositions(p);
    }

    private void drainInput(ServerPlayer p) {
        for (double[] s; (s = Live.swings.poll()) != null; ) {
            stats.swings++;
            long cue = Live.cueNanos;
            double ms = (s[1] - cue) / 1e6;
            if (cue != 0 && ms > 0 && ms < 1500) { stats.reactionSum += ms; stats.reactions++; Live.cueNanos = 0; }
        }
    }

    private void trackFall(ServerPlayer p) {
        if (!p.onGround()) {
            wasAirborne = true;
            airFall = Math.max(airFall, p.fallDistance);
        } else if (wasAirborne) {
            wasAirborne = false;
            if (airFall >= drill.min && drill.metric.equals("safe_landing")) {
                Scoring.Event e = new Scoring.Event();
                e.type = "landing";
                e.damage = fallDamage;
                judge(e);
            }
            airFall = 0;
            fallDamage = 0;
        }
    }

    private void trackShield() {
        if (bot == null) return;
        ItemStack off = bot.getOffhandItem();
        boolean down = !off.isEmpty() && bot.getCooldowns().isOnCooldown(off);
        if (down && shieldWasDown) return;
        if (down) {
            disabledNanos = System.nanoTime();
            Live.cueNanos = disabledNanos;
            Scoring.Event e = new Scoring.Event();
            e.type = "disable";
            if (drill.metric.equals("disables")) judge(e);
        }
        shieldWasDown = down;
    }

    private void cartError(String why) {
        Scoring.Event e = new Scoring.Event();
        e.type = "cart_error";
        e.weapon = why;
        judge(e);
        railNanos = cartNanos = 0;
    }

    /** Steps from the client: 1 rail, 2 TNT minecart, 3 flint and steel, 4 bow. */
    private void trackCart(ServerPlayer p) {
        for (long[] s; (s = Live.cartSteps.poll()) != null; ) {
            if (s[0] == 1) { railNanos = s[1]; arrowFired = false; }
            else if (s[0] == 2) {
                if (railNanos == 0) cartError("placed the cart before the rail");
                else cartNanos = s[1];
            } else {
                if (cartNanos == 0) cartError("ignited before the cart was placed");
                else if (s[0] == 4) arrowFired = true;
            }
        }
        boolean exists = !server.getLevel(p.level().dimension()).getEntities((Entity) null, new AABB(-30, 90, -30, 30, 140, 30),
                x -> BuiltInRegistries.ENTITY_TYPE.getKey(x.getType()).getPath().equals("tnt_minecart")).isEmpty();
        if (cartSeen && !exists && cartNanos != 0) {
            Scoring.Event e = new Scoring.Event();
            e.type = "cart";
            e.millis = (cartNanos - railNanos) / 1e6;
            e.flag = arrowFired;
            judge(e);
            railNanos = cartNanos = 0;
        }
        cartSeen = exists;
    }

    private void resetPositions(ServerPlayer p) {
        if (bot == null) return;
        inArena("fill -25 100 -25 25 103 25 air");
        inArena("kill @e[type=tnt_minecart]");
        String name = p.getGameProfile().name();
        heal(name);
        heal(bot.getStringUUID());
        place(p);
        lastX = p.getX();
        lastZ = p.getZ();
        java.util.Arrays.fill(speeds, 0);
        bot.snapTo(0.5, 100, 2.5, 180, 0);
        bot.setDeltaMovement(0, 0, 0);
        p.fallDistance = 0;
        wasAirborne = false;
        airFall = fallDamage = 0;
        railNanos = cartNanos = 0;
    }

    // ---- report ----

    private void finishReport(ServerPlayer p) {
        Path file = Config.dir().resolve("history.json");
        List<Scoring.Stats> history = new ArrayList<>();
        try {
            if (Files.exists(file)) {
                history = Config.GSON.fromJson(Files.readString(file), new TypeToken<List<Scoring.Stats>>() {}.getType());
            }
            say(p, drill.name + (Scoring.passed(drill, stats) ? ": PASSED" : ": not passed"));
            for (String line : Scoring.report(stats, history)) say(p, line);
            if (stats.attempts > 0) {
                history.add(stats);
                Files.writeString(file, Config.GSON.toJson(history));
            }
        } catch (IOException | RuntimeException e) {
            PvpTrainer.LOG.error("Report history failed", e);
        }
    }
}
