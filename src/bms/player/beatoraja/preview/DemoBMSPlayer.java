package bms.player.beatoraja.preview;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.property.EventDefinitions.EventType;

/**
 * プレイ画面のデモ。メモリ上の譜面({@link PreviewFixtures#playChart})を、本物のオートプレイと同じ順
 * (ロード → READY → プレイ → 完奏 → フェードアウト)で最後まで流し、Timer=0 から繰り返す。
 * 判定は描画と同じスレッドで行い、キー音・BGM・ガイド SE は鳴らさない。入力・BGA・スコアの読み書き・
 * 設定の保存・画面遷移も行わない。
 *
 * <p>シナリオ: 全部 PGREAT のオートプレイ / 中盤でところどころ見逃す(クリア) / 中盤から見逃し続けて閉店する
 * (ハードゲージ)。BATTLE の MISSES は 2P のほうが多く見逃し、1P が勝つ。</p>
 */
public final class DemoBMSPlayer extends BMSPlayer implements PreviewDemo {

	static final int AUTO = 0, MISSES = 1, FAILED = 2;
	static final List<String> SCENARIOS = List.of("AUTOPLAY", "MISSES", "FAILED");
	/** 見逃し始める位置(譜面の長さに対する割合) */
	static final double MISS_FROM = 0.4;
	/** MISSES で見逃す区間の終わり */
	static final double MISS_TO = 0.6;

	private final PreviewContext context;
	/** 自己ベストとターゲット(疑似プレイの結果) */
	private final ScoreData best, target;
	private boolean prepared;
	private int scenario = AUTO;

	/** BATTLE スキンのデモか */
	private final boolean battle;
	/** BATTLE の 2P 側のノーツ */
	private final Set<Note> notes2P = Collections.newSetFromMap(new IdentityHashMap<>());

	public DemoBMSPlayer(GameContext main, PreviewContext context, SkinType type) {
		this(main, context, PreviewFixtures.play(context.resource(), type), type.isBattle());
	}

	private DemoBMSPlayer(GameContext main, PreviewContext context, ScoreData[] scores, boolean battle) {
		super(main, context.timer(), context.resource(), silentAudio());
		this.context = context;
		this.battle = battle;
		best = scores[0];
		target = scores[1];
		if (battle) {
			final int keys = resource.getBMSModel().getMode().key;
			for (TimeLine tl : resource.getBMSModel().getAllTimeLines()) {
				for (int lane = keys / 2; lane < keys; lane++) {
					if (tl.getNote(lane) != null) {
						notes2P.add(tl.getNote(lane));
					}
				}
			}
		}
	}

	/** 何も鳴らさないオーディオ。判定のキー音・ガイド SE の出力先にする */
	static AudioDriver silentAudio() {
		return (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(), new Class<?>[] { AudioDriver.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "equals" -> proxy == args[0];
					case "hashCode" -> System.identityHashCode(proxy);
					case "toString" -> "silent audio (skin preview)";
					default -> defaultValue(method.getReturnType());
				});
	}

	private static Object defaultValue(Class<?> type) {
		if (!type.isPrimitive() || type == void.class) {
			return null;
		}
		if (type == boolean.class) {
			return false;
		}
		if (type == char.class) {
			return '\0';
		}
		if (type == float.class) {
			return 0f;
		}
		if (type == double.class) {
			return 0d;
		}
		if (type == long.class) {
			return 0L;
		}
		if (type == short.class) {
			return (short) 0;
		}
		if (type == byte.class) {
			return (byte) 0;
		}
		return 0;
	}

	/** 譜面の最初から(スキンを設定した後で呼ぶ) */
	void reset() {
		// 閉店はハードゲージで見せる。それ以外はプレイヤー設定のゲージ
		prepareDemoPlay(scenario == FAILED ? GrooveGauge.HARD : resource.getPlayerConfig().getGauge());
		getScoreDataProperty().setTargetScore(best.getExscore(), null, target.getExscore(), null,
				battle ? getJudgeManager().getScoreData().getNotes() : resource.getBMSModel().getTotalNotes());
		if (battle) {
			// BATTLE: ターゲットの値に 2P の現在のスコアを出す
			getScoreDataProperty().updateLiveRivalScore(0);
		}
		prepared = true;
	}

	@Override
	public boolean autoplayPresses(Note note) {
		if (scenario == AUTO) {
			return true;
		}
		final double position = (double) note.getMicroTime() / (resource.getBMSModel().getLastNoteTime() * 1000L);
		if (position < MISS_FROM) {
			return true;
		}
		// MISSES: 区間の中で、16分4つに1つ(BATTLE の 2P は2つに1つ)を見逃す。FAILED: 見逃し続ける
		return scenario == MISSES && (position > MISS_TO
				|| (note.getMicroTime() / 100_000) % (notes2P.contains(note) ? 2 : 4) != 0);
	}

	@Override
	public boolean isBattle() {
		return battle;
	}

	@Override
	public void rewind() {
		reset();
	}

	@Override
	public List<String> scenarios() {
		return SCENARIOS;
	}

	@Override
	public int scenario() {
		return scenario;
	}

	@Override
	public void setScenario(int index) {
		scenario = index;
	}

	@Override
	public void create() {
		// スキンは PreviewContext が読み込む
	}

	@Override
	public void render() {
		if (getSkin() == null) {
			return;
		}
		if (!prepared) {
			reset();
		}
		if (advanceDemoPlay()) {
			// restart でタイマーが全部消えるので、判定なども最初からにする
			context.restart();
			reset();
		}
	}

	@Override
	public void input() {
	}

	@Override
	public void stopPlay() {
		PreviewGuard.blocks("stop play");
	}

	@Override
	public void executeEvent(int id, int arg1, int arg2) {
		PreviewGuard.blocks("event " + id);
	}

	@Override
	public void executeEvent(EventType e, int arg1, int arg2) {
		PreviewGuard.blocks("event " + e.name());
	}

	@Override
	protected SkinOffset resolveOffsetValue(int id) {
		return context.offset(id);
	}
}
