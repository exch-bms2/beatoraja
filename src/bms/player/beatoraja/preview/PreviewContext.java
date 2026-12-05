package bms.player.beatoraja.preview;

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
 */
public final class PreviewContext implements Disposable {

	private final PreviewSandbox sandbox = new PreviewSandbox();
	private final TimerManager timer;
	private final PlayerResource resource;
	private final SkinOffset[] offsets;
	private MainState state;

	/** 本体の設定を読み取り専用で使い、曲情報はフィクスチャにする */
	public PreviewContext(MainController main, IntMap<SkinConfig.Offset> savedOffsets) {
		this(new TimerManager(), new PlayerResource(null, main.getConfig(), main.getPlayerConfig()), savedOffsets);
		resource.setSongdata(PreviewFixtures.song());
	}

	PreviewContext(TimerManager timer, PlayerResource resource, IntMap<SkinConfig.Offset> savedOffsets) {
		this.timer = timer;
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
		return PreviewGuard.call(sandbox, () -> {
			final MainState demo = PreviewStates.create(main, this, type);
			final Skin skin = SkinLoader.load(demo, type, config);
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
