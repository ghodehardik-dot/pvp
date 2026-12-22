package dev.pvptrainer;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Pick a weapon, drill, difficulty and kit. Buttons only send /pvptrain commands. */
public final class TrainerScreen extends Screen {
    private static int module, difficulty, kit; // 0 means the drill's default

    public TrainerScreen() { super(Component.literal("PvP Trainer")); }

    @Override
    protected void init() {
        List<String> modules = Config.drills.stream().map(d -> d.module).distinct().toList();
        List<String> diffs = new ArrayList<>(List.of("default", "dummy", "easy", "medium", "hard"));
        List<String> kits = new ArrayList<>(List.of("default"));
        kits.addAll(Config.kits.keySet());
        module %= modules.size();
        difficulty %= diffs.size();
        kit %= kits.size();
        int x = width / 2 - 100;

        add("Weapon: " + modules.get(module), x, 30, () -> { module++; rebuildWidgets(); });
        add("Difficulty: " + diffs.get(difficulty), x, 52, () -> { difficulty++; rebuildWidgets(); });
        add("Kit: " + kits.get(kit), x, 74, () -> { kit++; rebuildWidgets(); });
        int y = 102;
        for (Scoring.Drill d : Config.drills) {
            if (!d.module.equals(modules.get(module))) continue;
            add(d.name, x, y, () -> {
                String diff = difficulty == 0 ? d.difficulty : diffs.get(difficulty);
                String k = kit == 0 ? d.kit : kits.get(kit);
                send("pvptrain start " + d.id + " " + diff + " " + k);
            });
            y += 22;
        }
        add("Stop and restore", x, y + 6, () -> send("pvptrain stop"));
    }

    private void add(String label, int x, int y, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, 200, 20).build());
    }

    private void send(String command) {
        minecraft.player.connection.sendCommand(command);
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, title, width / 2, 12, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
