package bms.player.beatoraja.play;

import bms.player.beatoraja.MainController;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ScoreDataProperty;

/** Full grades only. PLUS advances on cumulative points; LIVE follows the current rate. */
final class DynamicRankTarget extends TargetProperty {
    private final boolean live;

    DynamicRankTarget(String id) {
        super(id);
        live = "RANK_NEXT_LIVE".equals(id);
    }

    @Override
    public String getName(MainController main) {
        return live ? "NEXT RANK LIVE" : "NEXT RANK+";
    }

    private static int next(int maximum, int points, double denominator) {
        int grade = denominator <= 0 || points * 9L < denominator * 6 ? 6
                : points * 9L < denominator * 7 ? 7 : 8;
        return (int) ((maximum * (long) grade + 8) / 9);
    }

    @Override
    public ScoreData getTarget(MainController main) {
        return start(main, scoring, live ? 0 : NextRankTargetProperty.previousBest(main));
    }

    ScoreData start(MainController main, ScoreData current, int best) {
        resetTarget();
        scoring = current;
        targetScore.setPlayer(getName(main));
        int maximum = maximum(main);
        assignTarget(next(maximum, live ? 0 : best, maximum), main);
        return targetScore;
    }

    void update(int passed, ScoreDataProperty properties) {
        int maximum = scoring.getRuleMaxScore();
        int points = scoring.getRuleScore();
        int previous = targetScore.getRuleScore();
        if (!live && points < previous) return;
        int value = next(maximum, points, live ? scoring.getRuleProgressMaximum(passed) : maximum);
        if (value != previous) {
            assignPoints(value);
            properties.updateTargetScore(value);
        }
    }

    @Override
    public ScoreData getCourseTarget(MainController main, ScoreData previousBest) {
        int maximum = courseNotes(main) * 2;
        ScoreData current = main.getPlayerResource().getCourseScoreData();
        int points = current != null ? current.getExscore() : 0;
        if (!live && previousBest != null) points = Math.max(points, previousBest.getExscore());
        return courseScore(main, getName(main), next(maximum, points, maximum));
    }
}
