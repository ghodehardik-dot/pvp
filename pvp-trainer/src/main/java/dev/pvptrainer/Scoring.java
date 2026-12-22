package dev.pvptrainer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pure Java: judging and round statistics. */
public final class Scoring {
    private Scoring() {}

    /** One drill as loaded from drills.json. */
    public static final class Drill {
        public String id, module, name, goal, kit, difficulty, botMode, metric, tip;
        public int target = 1, attempts = 10;
        public double min = 0, max = 0;
    }

    /** What happened in one attempt. Unused fields keep their defaults. */
    public static final class Event {
        public String type = "";      // hit, block, disable, swap, landing, cart, win, loss
        public String weapon = "";
        public double charge = 1, distance, damage, fall, speed, millis;
        public boolean crit, sprinting, blocked, flag;
    }

    public record Verdict(boolean success, String reason) {
        static Verdict ok(String r) { return new Verdict(true, r); }
        static Verdict fail(String r) { return new Verdict(false, r); }
    }

    private static String pct(double c) { return Math.round(c * 100) + "%"; }
    private static String one(double d) { return String.valueOf(Math.round(d * 10) / 10.0); }

    /** Returns null when the event is not an attempt at this drill. */
    public static Verdict judge(Drill d, Event e) {
        boolean hit = e.type.equals("hit");
        switch (d.metric) {
            case "charged_hits":
                if (!hit) return null;
                return e.charge >= d.min ? Verdict.ok("good timing") : Verdict.fail("swung at " + pct(e.charge) + " charge");
            case "spacing":
                if (e.type.equals("taken")) return Verdict.fail("got hit: stay at the edge of your reach");
                if (!hit) return null;
                return e.distance >= d.min ? Verdict.ok("good spacing") : Verdict.fail("too close: " + one(e.distance) + " blocks");
            case "crits":
                if (!hit) return null;
                if (e.crit) return Verdict.ok("critical hit");
                if (e.charge < 0.9) return Verdict.fail("swung at " + pct(e.charge) + " charge");
                if (e.sprinting) return Verdict.fail("still sprinting");
                return Verdict.fail(e.fall <= 0 ? "not falling yet" : "no critical");
            case "sprint_hits":
                if (!hit) return null;
                return e.sprinting ? Verdict.ok("sprint hit") : Verdict.fail("no sprint: tap W or S, then sprint again");
            case "win":
                if (e.type.equals("win")) return Verdict.ok("you won");
                return e.type.equals("loss") ? Verdict.fail("the bot won") : null;
            case "blocks":
                if (!e.type.equals("taken")) return null;
                return e.blocked ? Verdict.ok("blocked") : Verdict.fail("shield not up in time");
            case "disables":
                if (e.type.equals("disable")) return Verdict.ok("shield disabled");
                if (!hit) return null;
                return e.weapon.endsWith("_axe") ? null : Verdict.fail("use the axe on a raised shield");
            case "swap":
                if (e.type.equals("swap")) return e.millis <= d.max ? Verdict.ok("swap in " + Math.round(e.millis) + " ms")
                        : Verdict.fail("swap took " + Math.round(e.millis) + " ms");
                return null;
            case "bait":
                if (!hit && !e.type.equals("blocked_hit")) return null;
                return hit && e.flag ? Verdict.ok("punished the opening") : Verdict.fail(hit ? "no opening was baited" : "swung into the shield");
            case "smash":
                if (!hit) return null;
                if (!e.weapon.equals("mace")) return Verdict.fail("hit with " + e.weapon + ", not the mace");
                return e.fall >= d.min ? Verdict.ok("smash from " + one(e.fall) + " blocks")
                        : Verdict.fail("fell only " + one(e.fall) + " blocks, need " + one(d.min));
            case "safe_landing":
                if (!e.type.equals("landing")) return null;
                return e.damage <= 0 ? Verdict.ok("safe landing") : Verdict.fail("took " + one(e.damage) + " fall damage");
            case "jab":
                if (!hit) return null;
                return e.distance >= d.min ? Verdict.ok("good jab") : Verdict.fail("too close for the spear: " + one(e.distance));
            case "charge_damage":
                if (!hit) return null;
                return e.damage >= d.min ? Verdict.ok("charge did " + one(e.damage))
                        : Verdict.fail("only " + one(e.damage) + " damage: move faster into the target");
            case "lunge":
                if (!hit) return null;
                return e.speed >= d.min ? Verdict.ok("lunge connected") : Verdict.fail("hit without lunging");
            case "cart_order":
            case "cart_speed":
            case "cart_arrow":
                if (e.type.equals("cart_error")) return Verdict.fail(e.weapon);
                if (!e.type.equals("cart")) return null;
                if (d.metric.equals("cart_speed") && e.millis > d.max)
                    return Verdict.fail(Math.round(e.millis) + " ms, target " + Math.round(d.max));
                if (d.metric.equals("cart_arrow") && !e.flag) return Verdict.fail("cart exploded without your arrow");
                return Verdict.ok("cart set in " + Math.round(e.millis) + " ms");
            default:
                return null;
        }
    }

    /** Statistics for one round. */
    public static final class Stats {
        public String drill = "";
        public int swings, hits, crits, successes, attempts;
        public double chargeSum, dealt, taken, reactionSum;
        public int reactions;
        public final Map<String, Integer> mistakes = new HashMap<>();

        public double accuracy() { return swings == 0 ? 0 : Math.min(1, (double) hits / swings); }
        public double avgCharge() { return hits == 0 ? 0 : chargeSum / hits; }
        public double critRate() { return hits == 0 ? 0 : (double) crits / hits; }
        public double reactionMs() { return reactions == 0 ? 0 : reactionSum / reactions; }

        public void record(Verdict v) {
            attempts++;
            if (v.success()) successes++;
            // group "swung at 62% charge" and "swung at 40% charge" together
            else mistakes.merge(v.reason().replaceAll("[0-9.]+", "#"), 1, Integer::sum);
        }

        public String biggestMistake() {
            return mistakes.entrySet().stream().max(Map.Entry.comparingByValue())
                    .map(m -> m.getKey() + " (x" + m.getValue() + ")").orElse("none");
        }

        public double score() { return attempts == 0 ? 0 : (double) successes / attempts; }
    }

    public static boolean passed(Drill d, Stats s) { return s.successes >= d.target; }
    public static boolean over(Drill d, Stats s) { return passed(d, s) || s.attempts >= d.attempts; }

    public static List<String> report(Stats s, List<Stats> history) {
        List<String> out = new ArrayList<>();
        out.add("Score " + s.successes + "/" + s.attempts + " | accuracy " + pct(s.accuracy()) + " | avg charge " + pct(s.avgCharge()));
        out.add("Crit rate " + pct(s.critRate()) + " | reaction " + (s.reactions == 0 ? "n/a" : Math.round(s.reactionMs()) + " ms"));
        out.add("Damage dealt " + one(s.dealt) + " | taken " + one(s.taken));
        out.add("Biggest mistake: " + s.biggestMistake());
        double prev = 0;
        int n = 0;
        for (Stats h : history) if (h.drill.equals(s.drill)) { prev += h.score(); n++; }
        out.add(n == 0 ? "First round of this drill." : "Versus " + n + " past rounds: "
                + (s.score() >= prev / n ? "+" : "") + Math.round((s.score() - prev / n) * 100) + " points");
        return out;
    }
}
