package dev.pvptrainer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** JSON settings. Defaults are copied to config/pvptrainer on first use. */
public final class Config {
    public static final class BotSettings {
        public int reactionTicks = 10;
        public double aimErrorDeg, cps, minCharge = 1, shieldChance;
        public boolean strafe, moves, heals;
    }

    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static List<Scoring.Drill> drills = new ArrayList<>();
    public static Map<String, List<String>> kits;
    public static Map<String, BotSettings> bots;

    public static Path dir() { return FabricLoader.getInstance().getConfigDir().resolve("pvptrainer"); }

    public static void load() throws IOException {
        drills = read("drills.json", new TypeToken<List<Scoring.Drill>>() {}.getType());
        kits = read("kits.json", new TypeToken<Map<String, List<String>>>() {}.getType());
        bots = read("bots.json", new TypeToken<Map<String, BotSettings>>() {}.getType());
    }

    public static Scoring.Drill drill(String id) {
        return drills.stream().filter(d -> d.id.equals(id)).findFirst().orElse(null);
    }

    private static <T> T read(String name, Type type) throws IOException {
        Path file = dir().resolve(name);
        if (!Files.exists(file)) {
            Files.createDirectories(dir());
            try (InputStream in = Config.class.getResourceAsStream("/defaults/" + name)) {
                Files.copy(in, file);
            }
        }
        return GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
    }
}
