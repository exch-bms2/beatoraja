package bms.player.beatoraja.play;

import bms.model.BMSDecoder;
import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.judge.JudgeTestSupport;
import bms.player.beatoraja.play.judge.KeyboardJudgeCompatibilityTest;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.select.*;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.song.SongData;
import java.nio.charset.StandardCharsets;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

public final class GameStateLuaApiTest {
	public static void main(String[] args) throws Exception {
		var model = new BMSDecoder().decode("""
				#PLAYER 1
				#BPM 120
				#RANK 2
				#TOTAL 400
				#WAV01 tap.wav
				#00119:01
				#00219:01
				""".getBytes(StandardCharsets.UTF_8), "test.bme", false, new int[0]);
		var f = new KeyboardJudgeCompatibilityTest.Fixture(model, true);
		MainState player = f.player;
		set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{
				new BMSPlayer.PlayerProperty(null, f.judge, f.gauge, null)});
		check(player, "m.play_context()==nil and m.lane(0)==nil and m.lane(9)==nil and #m.judge_history()==0");
		set(player, BMSPlayer.class, "model", model);
		check(player, "m.play_context().lane_count==8 and m.lane(8).scratch and m.lane(7).note_count==2");
		check(player, "m.gauge_info().type==2 and m.gauge_info().max==100 and m.gauge_info(2)==nil");
		f.input.setKeyState(6, true, 2_003_000);
		f.judge.update(2_003_001);
		check(player, "m.lane(7).hit_count==1 and m.lane(7).last_timing==-3 and m.judge_history()[1].lane==7");
		var log = f.judge.getSkinJudgments();
		for (int i = 0; i < 300; i++) JudgeTestSupport.record(log, 0, 0, 1, i * 1000, (i % 2 == 0 ? 1 : -1) * 1500);
		check(player, "#m.judge_history(500)==256 and m.judge_history(1)[1].time==299 and #m.judge_history(-1)==0");
		check(player, "m.lane(1).fast==150 and m.lane(1).slow==150 and math.abs(m.lane(1).stddev-1.5)<0.001");
		f.judge.init(model, f.resource);
		check(player, "#m.judge_history()==0 and m.lane(1).judge==nil");
		doublePlay();
		select();
		result();
		System.out.println("GameStateLuaApiTest passed");
	}

	private static void doublePlay() throws Exception {
		var model = new BMSDecoder().decode("""
				#PLAYER 2
				#BPM 120
				#RANK 2
				#TOTAL 400
				#WAV01 tap.wav
				#00119:01
				#00129:01
				""".getBytes(StandardCharsets.UTF_8), "double.bme", false, new int[0]);
		var f = new KeyboardJudgeCompatibilityTest.Fixture(model, true);
		MainState player = f.player;
		set(player, BMSPlayer.class, "model", model);
		set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{
				new BMSPlayer.PlayerProperty(null, f.judge, f.gauge, null)});
		check(player, "m.play_context().player_count==1 and m.play_context().side_count==2 and #m.play_context().scores==1");
		var replay = new ReplayData();
		replay.keyModeConvert = KeyModeConvert.BATTLE.id();
		set(player, BMSPlayer.class, "playinfo", replay);
		f.resource.setOriginalMode(Mode.BEAT_7K);
		f.judge.init(model, f.resource);
		check(player, "m.play_context().battle and m.play_context().player_count==2 and m.play_context().key_mode_convert=='BATTLE'");
		check(player, "m.play_context().mode~=m.play_context().lane_mode and #m.play_context().scores==2");
		JudgeTestSupport.record(f.judge.getSkinJudgments(), 14, 1, 2, 2000000, 1234);
		check(player, "m.lane(15).side==2 and m.lane(15).judge==2 and m.lane(7).judge==nil and m.judge_history()[1].side==2");
		battleTimings(f, replay);
	}

	/** Real key presses of both players reach the result screen separately. */
	private static void battleTimings(KeyboardJudgeCompatibilityTest.Fixture f, ReplayData replay) throws Exception {
		set(f.player, BMSPlayer.class, "battle2P", new BattleGauge(f.gauge, new com.badlogic.gdx.utils.FloatArray[0], 2));
		set(f.player, MainState.class, "score", new bms.player.beatoraja.score.ScoreDataProperty());
		set(f.player, BMSPlayer.class, "poorLayerTime", new long[2]);
		f.input.setKeyState(15, true, 1_998_000);
		f.input.setKeyState(6, true, 2_003_000);
		f.judge.update(2_003_001);
		new PlayResultBuilder(f.player.main, f.resource, f.model, replay, 0, 0, () -> "").createScore(f.judge, f.gauge, BMSPlayer.STATE_FINISHED);
		int[] first = f.resource.getScoringTiming("beatoraja").timings(), second = f.resource.getBattleTiming().timings();
		if (first.length != 1 || first[0] != -3 || second.length != 1 || second[0] != 2)
			throw new AssertionError("BATTLE timings: " + java.util.Arrays.toString(first) + " / " + java.util.Arrays.toString(second));
	}

	private static void select() throws Exception {
		var selector = allocate(MusicSelector.class);
		var bars = allocate(BarManager.class);
		set(selector, MusicSelector.class, "manager", bars);
		set(selector, MusicSelector.class, "config", new PlayerConfig());
		check(selector, "m.select_context().count==0 and m.select_bar(1)==nil and m.play_context()==nil");
		var song = new SongData();
		song.setTitle("曲名");
		var bar = new SongBar(song);
		bar.setExistsReplay(1, true);
		set(bars, BarManager.class, "currentsongs", new Bar[]{bar});
		check(selector, "m.select_context().index==1 and m.select_bar(1).title=='曲名' and m.select_context().selected.replay[2]");
	}

	private static void result() throws Exception {
		var result = allocate(MusicResult.class);
		var resource = allocate(PlayerResource.class);
		set(result, MainState.class, "resource", resource);
		Object display = allocate(MusicResult.class.getDeclaredField("scoreDisplay").getType());
		set(display, display.getClass(), "resource", resource);
		set(result, MusicResult.class, "scoreDisplay", display);
		set(result, MusicResult.class, "nextClears", new java.util.HashMap<>());
		check(result, "m.result_context()==nil and m.judge_history()==nil");
		var current = new ScoreData();
		current.setEpg(12);
		resource.setScoreData(current);
		set(result, AbstractResult.class, "oldscore", new ScoreData());
		check(result, "m.result_context().exscore_diff==24 and m.result_context().current.judges[0].fast==12");
	}

	private static void check(MainState state, String expression) throws Exception {
		var lua = new SkinLuaAccessor(false);
		try {
			lua.exportMainStateAccessor(state);
			if (!lua.exec("local m=require('main_state') return " + expression).toboolean())
				throw new AssertionError(expression);
		} finally { lua.dispose(); }
	}
}
