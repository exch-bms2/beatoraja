package bms.player.beatoraja.preview;

import bms.player.beatoraja.MainController;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinObject.SkinOffset;
import bms.player.beatoraja.skin.property.EventFactory.EventType;

/**
 * 決定画面のデモ。本物と同じ順(入力受付開始 → シーン終了でフェードアウト)でタイマーを進め、
 * フェードアウトが終わったら Timer=0 から繰り返す。画面遷移・効果音・入力は行わない。
 */
public final class DemoMusicDecide extends MusicDecide {

	private final PreviewContext context;

	public DemoMusicDecide(MainController main, PreviewContext context) {
		super(main, context.timer(), context.resource());
		this.context = context;
	}

	@Override
	public void create() {
		// スキンは PreviewContext が読み込む
	}

	@Override
	public void prepare() {
		// 決定音を鳴らさない
	}

	@Override
	public void render() {
		final Skin skin = getSkin();
		if (skin != null) {
			DemoScript.advance(timer, skin, context, 0);
		}
	}

	@Override
	public void input() {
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
