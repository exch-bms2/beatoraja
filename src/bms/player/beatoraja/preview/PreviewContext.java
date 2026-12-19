package bms.player.beatoraja.preview;

import java.util.List;
import java.util.function.LongSupplier;

import bms.player.beatoraja.*;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinLoader;
import bms.player.beatoraja.skin.SkinObject.SkinOffset;
import bms.player.beatoraja.skin.SkinType;

import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.IntMap;

/**
 * スキンプレビュー1回分の環境。
 *
 * <p>デモ画面({@link PreviewStates})に、本体と共有しないタイマー・PlayerResource・スキンオフセット・隔離環境を与える。
 * スキンの読み込みと描画は {@link PreviewGuard} のスコープ内で行うので、音・保存・IR送信などは実行されず、
 * Lua の io の書き込みは {@link PreviewSandbox} に入る。</p>
 *
 * <p>プレビューの操作(一時停止・最初から・シーク・シナリオの切り替え)もここで行う。タイマーはプレビュー専用の時計
 * ({@link PreviewClock})で動くので、一時停止すると止まり、シークすると進む。</p>
 */
public final class PreviewContext implements Disposable {

	/** シークで時計を進めるときの1フレームの長さ(ms)。台本・判定はこの間隔で進む */
	static final long SEEK_FRAME = 16;

	private final PreviewSandbox sandbox = new PreviewSandbox();
	private final PreviewClock clock;
	private final TimerManager timer;
	private final PlayerResource resource;
	private final SkinOffset[] offsets;
	private MainState state;

	/** 本体の設定を読み取り専用で使い、曲情報はフィクスチャにする */
	public PreviewContext(MainController main, IntMap<SkinConfig.Offset> savedOffsets) {
		this(System::nanoTime, new PlayerResource(null, main.getConfig(), main.getPlayerConfig()), savedOffsets);
		resource.setSongdata(PreviewFixtures.song());
	}

	/**
	 * @param nanos 元の時計(ナノ秒)。テストでは手で進める
	 */
	PreviewContext(LongSupplier nanos, PlayerResource resource, IntMap<SkinConfig.Offset> savedOffsets) {
		this.clock = new PreviewClock(nanos);
		this.timer = new TimerManager(clock::now);
		this.resource = resource;
		this.offsets = createOffsets(savedOffsets);
	}

	/** 保存済みのオフセットから、全IDぶんのオフセットを作る(本体のオフセットとは別物) */
	public static SkinOffset[] createOffsets(IntMap<SkinConfig.Offset> saved) {
		final SkinOffset[] values = new SkinOffset[MainController.offsetCount];
		for (int id = 0; id < values.length; id++) {
			final SkinOffset value = values[id] = new SkinOffset();
			final SkinConfig.Offset offset = saved != null ? saved.get(id) : null;
			if (offset != null) {
				value.x = offset.x; value.y = offset.y; value.w = offset.w;
				value.h = offset.h; value.r = offset.r; value.a = offset.a;
			}
		}
		return values;
	}

	/** 種別ごとのデモ画面を作り、スキンを読み込んで Timer=0 から開始する。読み込めなければ null */
	public Skin load(MainController main, SkinType type, SkinConfig config) {
		return load(main, type, config, false);
	}

	public Skin load(MainController main, SkinType type, SkinConfig config, boolean reload) {
		sandbox.reloading = reload;
		return PreviewGuard.call(sandbox, () -> {
			final MainState demo = PreviewStates.create(main, this, type);
			final Skin skin = reload ? SkinLoader.loadPracticePreview(demo, type, config)
					: SkinLoader.load(demo, type, config);
			if (skin == null) {
				demo.dispose();
				return null;
			}
			attach(demo, skin);
			return skin;
		});
	}

	/** デモ画面とスキンを結び付けて開始する(テストからも使う) */
	void attach(MainState demo, Skin skin) {
		state = demo;
		demo.setSkin(skin);
		if (demo instanceof DemoBMSPlayer play) {
			// レーン・判定はスキンが要る。スキンのプロパティが読む前に用意する
			play.reset();
		}
		skin.prepare(demo);
		restart();
	}

	/** Timer=0 からやり直す。デモ画面の台本が一巡したときにも呼ばれる */
	public void restart() {
		timer.setMainState(state);
		if (state != null && state.getSkin() != null) {
			state.getSkin().resetTimers();
		}
	}

	/** Timer=0 からの経過時間(ms) */
	public long time() {
		return timer.getNowTime();
	}

	public boolean isPaused() {
		return clock.isPaused();
	}

	/** 一時停止する・再開する。止めている間もスキンは描画する(時間が進まない) */
	public void setPaused(boolean paused) {
		clock.setPaused(paused);
		timer.update();
	}

	/** Timer=0 から、デモの台本も最初からやり直す */
	public void rewind() {
		PreviewGuard.run(sandbox, this::rewindNow);
	}

	private void rewindNow() {
		restart();
		if (state instanceof PreviewDemo demo) {
			demo.rewind();
		}
	}

	/**
	 * 前後に移動する。進めるときは {@link #SEEK_FRAME} ごとに台本・判定を進め(描画はしない)、
	 * 戻すときは Timer=0 からやり直して目的の時刻まで進める。デモが一巡したときは、本物と同じように最初に戻る
	 *
	 * @param millis 移動する時間(ms)。負なら戻る
	 */
	public void seek(long millis) {
		PreviewGuard.run(sandbox, () -> {
			timer.update();
			final long target = Math.max(0, timer.getNowTime() + millis);
			if (millis < 0) {
				rewindNow();
			}
			long remaining = target - timer.getNowTime();
			while (remaining > 0 && state != null) {
				final long step = Math.min(SEEK_FRAME, remaining);
				clock.skip(step * 1_000_000L);
				remaining -= step;
				timer.update();
				state.render();
			}
		});
	}

	/** 選べるシナリオの名前(デモ画面ごと)。なければ空 */
	public List<String> scenarios() {
		return state instanceof PreviewDemo demo ? demo.scenarios() : List.of();
	}

	public int scenario() {
		return state instanceof PreviewDemo demo ? demo.scenario() : 0;
	}

	/** シナリオを切り替えて、最初からやり直す */
	public void setScenario(int index) {
		if (state instanceof PreviewDemo demo && index >= 0 && index < demo.scenarios().size()) {
			PreviewGuard.run(sandbox, () -> {
				demo.setScenario(index);
				rewindNow();
			});
		}
	}

	/** 1フレーム分進めて描画する。batch は begin 済みであること */
	public void renderFrame(SpriteBatch batch) {
		PreviewGuard.run(sandbox, () -> {
			timer.update();
			state.render();
			final Skin skin = state.getSkin();
			if (skin != null) {
				skin.updateCustomObjects(state);
				skin.drawAllObjectsSafely(batch, state);
			}
		});
	}

	/** タイマー・台本だけ1フレーム分進める(描画なし。テスト用) */
	void update() {
		PreviewGuard.run(sandbox, () -> {
			timer.update();
			state.render();
		});
	}

	public SkinOffset offset(int id) {
		return id >= 0 && id < offsets.length ? offsets[id] : null;
	}

	public PreviewSandbox sandbox() {
		return sandbox;
	}

	public TimerManager timer() {
		return timer;
	}

	public PlayerResource resource() {
		return resource;
	}

	public MainState state() {
		return state;
	}

	public Skin skin() {
		return state != null ? state.getSkin() : null;
	}

	@Override
	public void dispose() {
		PreviewGuard.run(sandbox, () -> {
			if (state != null) {
				state.dispose();
				state = null;
			}
		});
		resource.dispose();
	}
}
