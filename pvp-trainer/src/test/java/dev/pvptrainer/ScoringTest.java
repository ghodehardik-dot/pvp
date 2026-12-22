package dev.pvptrainer;

import java.util.List;

public class ScoringTest {
    static int checks;
    static void check(boolean b, String what) { checks++; if (!b) throw new AssertionError(what); }

    static Scoring.Drill drill(String metric, double min, double max) {
        Scoring.Drill d = new Scoring.Drill();
        d.id = "t"; d.metric = metric; d.min = min; d.max = max; d.target = 2; d.attempts = 3;
        return d;
    }

    static Scoring.Event event(String type) { Scoring.Event e = new Scoring.Event(); e.type = type; return e; }

    public static void main(String[] args) {
        Scoring.Event hit = event("hit");
        hit.charge = 0.62;
        Scoring.Verdict v = Scoring.judge(drill("charged_hits", 0.95, 0), hit);
        check(!v.success() && v.reason().equals("swung at 62% charge"), "charge reason");
        hit.charge = 1;
        check(Scoring.judge(drill("charged_hits", 0.95, 0), hit).success(), "full charge");
        hit.weapon = "mace"; hit.fall = 2;
        check(!Scoring.judge(drill("smash", 5, 0), hit).success(), "short fall");
        hit.fall = 8;
        check(Scoring.judge(drill("smash", 5, 0), hit).success(), "smash");
        check(Scoring.judge(drill("smash", 5, 0), event("taken")) == null, "irrelevant event ignored");
        Scoring.Event cart = event("cart");
        cart.millis = 900;
        check(!Scoring.judge(drill("cart_speed", 0, 700), cart).success(), "slow cart");
        check(!Scoring.judge(drill("cart_arrow", 0, 0), cart).success(), "no arrow");

        Scoring.Drill d = drill("charged_hits", 0.95, 0);
        Scoring.Stats s = new Scoring.Stats();
        s.drill = "t";
        check(s.accuracy() == 0 && s.avgCharge() == 0, "empty stats");
        s.record(new Scoring.Verdict(false, "swung at 62% charge"));
        s.record(new Scoring.Verdict(false, "swung at 40% charge"));
        check(s.biggestMistake().endsWith("(x2)"), "mistakes grouped");
        check(!Scoring.over(d, s), "not over");
        s.record(new Scoring.Verdict(true, "ok"));
        check(Scoring.over(d, s) && !Scoring.passed(d, s), "over and failed");
        check(Scoring.report(s, List.of()).get(4).startsWith("First"), "no history");
        check(Scoring.report(s, List.of(s)).get(4).contains("+0"), "history delta");
        System.out.println("scoring tests passed: " + checks + " checks");
    }
}
