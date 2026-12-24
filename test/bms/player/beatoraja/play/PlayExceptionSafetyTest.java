package bms.player.beatoraja.play;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

import bms.model.BMSModel;
import bms.model.LongNote;
import bms.model.Mode;
import bms.model.NormalNote;
import bms.model.TimeLine;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.audio.PCM;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.pattern.LongNoteModifier;
import bms.player.beatoraja.pattern.ModeModifier;
import bms.player.beatoraja.pattern.PatternModifier;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.MainStateType;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.JudgeManager;
import bms.player.beatoraja.play.judge.KeyboardJudgeCompatibilityTest;
import bms.player.beatoraja.play.skin.PlaySkin;

/** Unusual charts, options, audio files and skins must not end the game or silently stop judging during play. */
public final class PlayExceptionSafetyTest {

	public static void main(String[] args) throws Exception {
		popnPlayableRandom();
		longNoteRemoval();
		brokenWav();
		judgeRegions();
		judgeThreadFailure();
		joinJudge();
		unplayable();
		ghosts();
		skinObjects();
		System.out.println("PlayExceptionSafetyTest passed");
		System.exit(0);
	}

	/** S-RANDOM-PLAYABLE picked from an empty list when no button combination was left. */
	private static void popnPlayableRandom() {
		for (int seed = 0; seed < 300; seed++) {
			BMSModel model = chart(Mode.POPN_9K, seed, 0, 25_000);
			int notes = notes(model);
			var config = new PlayerConfig();
			config.setHranThresholdBPM(120);
			PatternModifier.create(9, 0, Mode.POPN_9K, config.getHranThresholdBPM()).modify(model);
			check(notes(model) == notes, "Keeps every note");
		}
	}

	private static void longNoteRemoval() {
		for (int seed = 0; seed < 200; seed++) {
			for (Mode mode : new Mode[] { Mode.BEAT_5K, Mode.BEAT_7K, Mode.KEYBOARD_24K }) {
				BMSModel model = chart(mode, seed, 0.4, 100_000);
				new LongNoteModifier(0, 0.5, seed).modify(model);
				verifyPairs(model);
				var config = new PlayerConfig();
				var setting = new KeyModeConvert.Setting(KeyModeConvert.DOUBLE_MIRROR, 1, 0, 0);
				if (setting.target(mode) == null) continue;
				PatternModifier.create(2, 0, mode, config.getHranThresholdBPM()).modify(model);
				new ModeModifier(setting, config.getHranThresholdBPM()).modify(model);
				verifyPairs(model);
			}
		}
		BMSModel all = chart(Mode.BEAT_7K, 1, 0.4, 100_000);
		int starts = longStarts(all), notes = notes(all);
		check(starts > 0, "The fixture has long notes");
		new LongNoteModifier(0, 1.0, 1).modify(all);
		check(longStarts(all) == 0 && notes(all) == notes - starts, "Rate 1 turns every long note into a normal note");
	}

	/** A long note must stay whole: start and end point to each other on the same lane. */
	private static void verifyPairs(BMSModel model) {
		for (int lane = 0; lane < model.getMode().key; lane++) {
			LongNote open = null;
			for (TimeLine tl : model.getAllTimeLines()) {
				if (!(tl.getNote(lane) instanceof LongNote ln)) continue;
				if (ln.isEnd()) {
					check(open != null && open.getPair() == ln, "Long note end without its start");
					open = null;
				} else {
					check(open == null, "Long note start without its end");
					open = ln;
				}
			}
			check(open == null, "Long note start without its end");
		}
	}

	private static void brokenWav() throws Exception {
		Path root = Files.createTempDirectory("play-exception-");
		try {
			var driver = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
					new Class<?>[] { AudioDriver.class }, (proxy, method, values) -> null);
			int[][] formats = { { 0, 44100, 16 }, { 1, 44100, 0 }, { 1, 44100, 4 }, { 1, 0, 16 }, { 2, -1, 16 } };
			for (int[] f : formats) {
				Path wav = root.resolve("broken.wav");
				Files.write(wav, wav(f[0], f[1], f[2]));
				within("WAV " + f[0] + "ch " + f[1] + "Hz " + f[2] + "bit",
						() -> check(PCM.load(wav, driver) == null, "A broken WAV is skipped"));
			}
			Path wav = root.resolve("good.wav");
			Files.write(wav, wav(2, 44100, 16));
			check(PCM.load(wav, driver) != null, "A normal WAV still loads");
		} finally {
			TestFiles.deleteTree(root);
		}
	}

	private static byte[] wav(int channels, int rate, int bits) {
		ByteBuffer b = ByteBuffer.allocate(444).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes()).putInt(436).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) channels)
				.putInt(rate).putInt(rate * channels * bits / 8).putShort((short) (channels * bits / 8)).putShort((short) bits)
				.put("data".getBytes()).putInt(400);
		return b.array();
	}

	/** Lanes that do not divide evenly by the skin's judge regions, and more regions than timers. */
	private static void judgeRegions() throws Exception {
		for (Mode mode : new Mode[] { Mode.BEAT_5K, Mode.BEAT_7K, Mode.BEAT_14K, Mode.POPN_9K }) {
			for (int regions = 0; regions <= 12; regions++) {
				BMSModel model = fullChart(mode);
				var fixture = new KeyboardJudgeCompatibilityTest.Fixture(model, true);
				((PlaySkin) ((MainState) fixture.player).getSkin()).setJudgeregion(regions);
				fixture.judge.init(model, fixture.resource);
				press(fixture);
				check(fixture.judge.getJudgeCount(0) == mode.key, "Judges every lane : " + mode + " regions " + regions
						+ " judged " + fixture.judge.getJudgeCount(0));
			}
		}
	}

	private static void press(KeyboardJudgeCompatibilityTest.Fixture fixture) {
		int[][] keys = new LaneProperty(fixture.model.getMode()).getLaneKeyAssign();
		for (int[] lane : keys) fixture.input.setKeyState(lane[0], true, 1_000_000);
		for (long time = 990_000; time < 1_100_000; time += 1000) fixture.judge.update(time);
	}

	/** An exception on the judge thread keeps the song going but never saves its score. */
	private static void judgeThreadFailure() throws Exception {
		var resource = new PlayerResource(null, new Config(), new PlayerConfig());
		resource.setUpdateScore(true);
		resource.setUpdateCourseScore(true);
		resource.setPlayMode(BMSPlayerMode.PLAY);
		for (var rule : SecondaryScoringRule.values()) resource.setScoringEligibility(rule, new ScoringEligibility(true, 1));
		var main = KeyboardQueueTestSupport.allocate(MainController.class);
		KeyboardQueueTestSupport.set(main, MainController.class, "input",
				KeyboardQueueTestSupport.input(new PlayerConfig().getMode7().getKeyboardConfig()));
		var player = KeyboardQueueTestSupport.allocate(BrokenJudgePlayer.class);
		var timer = new TimerManager();
		timer.update();
		timer.setMicroTimer(bms.player.beatoraja.skin.SkinProperty.TIMER_PLAY, timer.getNowMicroTime());
		KeyboardQueueTestSupport.set(player, MainState.class, "main", main);
		KeyboardQueueTestSupport.set(player, MainState.class, "resource", resource);
		KeyboardQueueTestSupport.set(player, MainState.class, "timer", timer);
		// Never initialized, so every update throws.
		player.broken = KeyboardQueueTestSupport.allocate(JudgeManager.class);
		var input = new KeyInputProccessor(player, new LaneProperty(Mode.BEAT_7K));
		input.startJudge(fullChart(Mode.BEAT_7K), null, 0);
		within("Judge failure", () -> {
			while (resource.isUpdateScore()) {
				timer.update();
				Thread.sleep(1);
			}
		});
		var field = KeyInputProccessor.class.getDeclaredField("judge");
		field.setAccessible(true);
		for (int i = 0; i < 50; i++) {
			timer.update();
			Thread.sleep(1);
		}
		check(((Thread) field.get(input)).isAlive(), "The judge thread goes on");
		input.stopJudge(false);
		check(!resource.isUpdateCourseScore(), "The course score is not saved either");
		for (var rule : SecondaryScoringRule.values()) {
			var eligibility = resource.getScoringEligibility(rule);
			check(!eligibility.updateScore() && eligibility.assist() == 1, "No rule score is saved");
		}
	}

	private static final class BrokenJudgePlayer extends BMSPlayer {
		AbstractJudgeManager broken;
		private BrokenJudgePlayer() { super(null, null); }
		@Override public AbstractJudgeManager getJudgeManager() { return broken; }
	}

	private static void joinJudge() throws Exception {
		Thread stuck = new Thread(() -> {
			try { Thread.sleep(60_000); } catch (InterruptedException e) { }
		});
		stuck.setDaemon(true);
		stuck.start();
		check(!KeyInputProccessor.joinJudge(stuck, 50), "Gives up on a stuck thread without throwing");
		stuck.interrupt();
		Thread.currentThread().interrupt();
		check(KeyInputProccessor.joinJudge(stuck, 5000), "Still waits when this thread was interrupted");
		check(Thread.interrupted(), "And keeps the interruption");
	}

	private static void unplayable() throws Exception {
		var main = KeyboardQueueTestSupport.allocate(MainController.class);
		var resource = new PlayerResource(null, new Config(), new PlayerConfig());
		resource.setPlayMode(BMSPlayerMode.PLAY);
		for (Mode mode : Mode.values()) {
			KeyboardQueueTestSupport.set(resource, PlayerResource.class, "model", fullChart(mode));
			check(playable(main, resource) == (mode != Mode.POPN_5K), "A mode without a play skin returns to selection : " + mode);
		}
		KeyboardQueueTestSupport.set(resource, PlayerResource.class, "model", fullChart(Mode.BEAT_7K));
		resource.setCourseBMSModels(new BMSModel[] { fullChart(Mode.BEAT_7K), fullChart(Mode.BEAT_7K) });
		resource.setPlayMode(BMSPlayerMode.REPLAY_1);
		check(playable(main, resource), "The first song loads its replays itself");
		var replay = new ReplayData();
		resource.addCourseReplay(replay);
		check(resource.getCurrentCourseReplay() == replay && playable(main, resource), "Plays a recorded song");
		KeyboardQueueTestSupport.set(resource, PlayerResource.class, "courseindex", 1);
		check(resource.getCurrentCourseReplay() == null && !playable(main, resource), "Stops where the replay ends");
	}

	private static boolean playable(MainController main, PlayerResource resource) throws Exception {
		var method = MainController.class.getDeclaredMethod("playableState", MainStateType.class, PlayerResource.class);
		method.setAccessible(true);
		return method.invoke(main, MainStateType.PLAY, resource) == MainStateType.PLAY;
	}

	/** Practice and broken ghosts can pass more notes than the ghost has. */
	private static void ghosts() {
		var property = new ScoreDataProperty();
		property.setTargetScore(4, new int[] { 0, 0 }, 4, new int[] { 0, 0 }, 2);
		var score = new ScoreData();
		score.setNotes(2);
		property.update(score, 3);
		check(property.getNowBestScore() == 4 && property.getNowRivalScore() == 4, "Counts the ghost it has");
	}

	private static void skinObjects() throws Exception {
		var skin = KeyboardQueueTestSupport.allocate(PlaySkin.class);
		KeyboardQueueTestSupport.set(skin, Skin.class, "failedObjects",
				java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
		var object = new BrokenObject();
		object.draw = true;
		var prepare = Skin.class.getDeclaredMethod("prepareObject", SkinObject.class, long.class, MainState.class);
		prepare.setAccessible(true);
		prepare.invoke(skin, object, 0L, null);
		check(!object.draw, "An object that cannot be prepared is not drawn");
		object.draw = true;
		var draw = Skin.class.getDeclaredMethod("drawOrSkip", SkinObject.class);
		draw.setAccessible(true);
		draw.invoke(skin, object);
		check(!object.draw, "An object that cannot be drawn is skipped");
	}

	private static final class BrokenObject extends SkinObject {
		@Override public void prepare(long time, MainState state) { throw new IllegalStateException("Synthetic prepare failure"); }
		@Override public void draw(Skin.SkinObjectRenderer sprite) { throw new IllegalStateException("Synthetic draw failure"); }
		@Override public void dispose() { }
	}

	private static BMSModel fullChart(Mode mode) {
		var tl = new TimeLine(1, 1_000_000, mode.key);
		tl.setBPM(150);
		for (int lane = 0; lane < mode.key; lane++) tl.setNote(lane, new NormalNote(1));
		var last = new TimeLine(60, 60_000_000, mode.key);
		last.setBPM(150);
		return model(mode, List.of(tl, last));
	}

	private static BMSModel chart(Mode mode, int seed, double longRate, long interval) {
		var random = new Random(seed);
		var timelines = new ArrayList<TimeLine>();
		var open = new LongNote[mode.key];
		final int length = 40;
		final double density = 0.2 + random.nextDouble() * 0.5;
		for (int i = 0; i < length; i++) {
			var tl = new TimeLine(i / 16.0, i * interval, mode.key);
			tl.setBPM(150);
			for (int lane = 0; lane < mode.key; lane++) {
				if (open[lane] != null) {
					if (i == length - 1 || random.nextInt(4) == 0) {
						var end = new LongNote(-2);
						tl.setNote(lane, end);
						open[lane].setPair(end);
						open[lane] = null;
					}
				} else if (random.nextDouble() < density) {
					if (i < length - 1 && random.nextDouble() < longRate) {
						tl.setNote(lane, open[lane] = new LongNote(1));
					} else {
						tl.setNote(lane, new NormalNote(1));
					}
				}
			}
			timelines.add(tl);
		}
		return model(mode, timelines);
	}

	private static BMSModel model(Mode mode, List<TimeLine> timelines) {
		var model = new BMSModel();
		model.setMode(mode);
		model.setBpm(150);
		model.setJudgerank(100);
		model.setTotal(200);
		model.setAllTimeLine(timelines.toArray(TimeLine[]::new));
		return model;
	}

	private static int notes(BMSModel model) {
		int count = 0;
		for (TimeLine tl : model.getAllTimeLines())
			for (int lane = 0; lane < model.getMode().key; lane++) if (tl.getNote(lane) != null) count++;
		return count;
	}

	private static int longStarts(BMSModel model) {
		int count = 0;
		for (TimeLine tl : model.getAllTimeLines())
			for (int lane = 0; lane < model.getMode().key; lane++)
				if (tl.getNote(lane) instanceof LongNote ln && !ln.isEnd()) count++;
		return count;
	}

	private interface Body { void run() throws Exception; }

	private static void within(String name, Body body) throws Exception {
		var failure = new AtomicReference<Throwable>();
		Thread thread = new Thread(() -> {
			try { body.run(); } catch (Throwable e) { failure.set(e); }
		});
		thread.setDaemon(true);
		thread.start();
		thread.join(Duration.ofSeconds(20).toMillis());
		check(!thread.isAlive(), name + " did not finish");
		if (failure.get() != null) throw new AssertionError(name, failure.get());
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
