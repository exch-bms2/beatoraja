package bms.player.beatoraja.play;

import java.util.Arrays;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ScoreDataProperty;

public final class DynamicRankTargetTest {
    public static void main(String[] args) {
        PlayerConfig player = new PlayerConfig();
        String[] defaults = player.getTargetlist();
        String[] old = Arrays.stream(defaults).filter(id -> !id.startsWith("RANK_NEXT_")).toArray(String[]::new);
        assert defaults.length == old.length + 2;
        player.setTargetlist(old);
        player.validate();
        player.validate();
        assert Arrays.equals(player.getTargetlist(), defaults);
        player.setTargetlist(new String[] {"RANK_NEXT", "MAX"});
        player.validate();
        assert Arrays.equals(player.getTargetlist(), new String[] {"RANK_NEXT", "MAX"});

        var plus = (DynamicRankTarget) TargetProperty.getTargetProperty("RANK_NEXT_PLUS");
        var live = (DynamicRankTarget) TargetProperty.getTargetProperty("RANK_NEXT_LIVE");
        var score = new ScoreData();
        score.setNotes(90);
        assert plus.start(null, score, 120).getRuleScore() == 140;
        assert plus.start(null, score, 140).getRuleScore() == 160;
        var target = plus.start(null, score, 0);
        var props = new ScoreDataProperty();
        props.setTargetScore(0, target.getRuleScore(), 90);
        assert target.getRuleScore() == 120;
        score.setEpg(59);
        props.update(score, 60);
        plus.update(60, props);
        assert props.getRivalScore() == 120;
        score.setEpg(60);
        props.update(score, 63);
        plus.update(63, props);
        assert target.getRuleScore() == 140 && props.getNowRivalScore() == 98;
        score.setEpg(70);
        props.update(score, 72);
        plus.update(72, props);
        assert props.getRivalScore() == 160;
        score.setEpg(90);
        props.update(score, 90);
        plus.update(90, props);
        assert props.getRivalScore() == 160;

        score.setNotes(5);
        score.setNativeMaxScore(101);
        score.setNativeScore(0);
        score.setRuleProgressMaxima(new int[] {0, 9, 18, 27, 45, 101});
        target = live.start(null, score, 101);
        assert target.getRuleScore() == 68;
        props.setTargetScore(101, null, 68, null, 5, 101);
        int[] points = {0, 6, 14, 17, 34, 101};
        int[] expected = {68, 79, 90, 68, 79, 90};
        for (int i = 0; i < points.length; i++) {
            score.setNativeScore(points[i]);
            props.update(score, i);
            live.update(i, props);
            assert target.getRuleScore() == expected[i] && target.getExscore() == expected[i] : i;
            assert props.getRivalScore() == expected[i] && props.getBestScore() == 101;
        }
    }
}
