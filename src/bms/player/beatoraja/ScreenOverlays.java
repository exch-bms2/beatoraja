package bms.player.beatoraja;

import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputMultiplexer;

import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;
import bms.player.beatoraja.ir.IRFavoriteSync;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.skin.PlaySkin;
import bms.player.beatoraja.play.skin.SkinAdjustmentOverlay;
import bms.player.beatoraja.result.FavoriteReviewOverlay;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.song.SongData;

/**
 * 画面の上に重ねて出すスキン調整とお気に入り・評価の画面。出している間は、入力をその画面へ向ける。
 *
 * The skin adjustment and the favorite review shown over a screen. Input goes to them while they are open.
 */
final class ScreenOverlays {

	private final Config config;
	private final PlayerConfig player;
	private final BMSPlayerInputProcessor input;
	private final IRFavoriteSync favoriteSync;
	private final IntFunction<SkinOffset> offsets;
	private final ToIntFunction<SongData> reviewLnMode;
	private final Runnable adjustmentClosed;

	private SkinAdjustmentOverlay skinAdjustment;
	private FavoriteReviewOverlay favoriteOverlay;

	// このフレームの初めの様子 / as of the start of this frame
	private boolean toggleAdjustment;
	private boolean adjustmentWasOpen;

	/**
	 * @param favoriteSync     お気に入りを送るIR。なければ null / the IR for favorites, or null
	 * @param offsets          スキンのオフセット / the live skin offsets
	 * @param reviewLnMode     譜面の評価に使うLNモード / the LN mode used for the review of a chart
	 * @param adjustmentClosed スキン調整を閉じたときに呼ぶ / called when the skin adjustment closes
	 */
	ScreenOverlays(Config config, PlayerConfig player, BMSPlayerInputProcessor input, IRFavoriteSync favoriteSync,
			IntFunction<SkinOffset> offsets, ToIntFunction<SongData> reviewLnMode, Runnable adjustmentClosed) {
		this.config = config;
		this.player = player;
		this.input = input;
		this.favoriteSync = favoriteSync;
		this.offsets = offsets;
		this.reviewLnMode = reviewLnMode;
		this.adjustmentClosed = adjustmentClosed;
	}

	/** 重ねた画面があればそれへ、なければ今の画面へ入力を向ける。 / Directs input to the open overlay, or else to the current screen. */
	void updateInputProcessor(MainState current) {
		if (favoriteOverlay != null) {
			Gdx.input.setInputProcessor(favoriteOverlay.stage());
		} else if (skinAdjustment != null) {
			Gdx.input.setInputProcessor(skinAdjustment.stage());
		} else if (current.getStage() != null) {
			Gdx.input.setInputProcessor(new InputMultiplexer(input.getSkinMouseInput(), current.getStage(), input.getKeyBoardInputProcesseor()));
		} else {
			Gdx.input.setInputProcessor(new InputMultiplexer(input.getSkinMouseInput(), input.getKeyBoardInputProcesseor()));
		}
	}

	/** 描画の前に呼ぶ。キーが押されていれば、スキン調整を開く。 / Called before drawing; opens the skin adjustment on its key. */
	void beginFrame(MainState current) {
		toggleAdjustment = current instanceof BMSPlayer
				&& input.getKeyBoardInputProcesseor().isOverlayTogglePressed();
		adjustmentWasOpen = skinAdjustment != null;
		if (!adjustmentWasOpen && toggleAdjustment && current instanceof BMSPlayer play && play.canAdjustSkin()
				&& (play.getStage() == null || play.getStage().getKeyboardFocus() == null)) {
			skinAdjustment = new SkinAdjustmentOverlay((PlaySkin) play.getSkin(), offsets, config.getSystemfontpath(),
					play.canPreviewSkin(), play::previewSkinChoices);
			input.setOverlayInput(true);
			updateInputProcessor(current);
			if (Gdx.input.isCursorCatched()) Gdx.input.setCursorCatched(false);
		}
	}

	/**
	 * 今の画面の後に描く。閉じる操作もここで受ける。 / Draws after the current screen, and handles closing.
	 *
	 * @return 重ねた画面がこのフレームの入力を使ったか / whether an overlay took the input of this frame
	 */
	boolean render(MainState current) {
		if (favoriteOverlay != null) {
			if (favoriteOverlay.owner() != current || favoriteOverlay.closeRequested() || Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE))
				closeFavoriteReview(current);
			else favoriteOverlay.draw();
			return true;
		}
		if (input.isActivated(KeyboardShortcut.OPEN_REVIEW_REACTIONS)
				&& (current.getStage() == null || current.getStage().getKeyboardFocus() == null)) {
			openFavoriteReview(current);
			if (favoriteOverlay != null) return true;
		}
		if (skinAdjustment != null) {
			Boolean save = skinAdjustment.saveRequested();
			if (save != null || (adjustmentWasOpen && toggleAdjustment) || Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE))
				finishSkinAdjustment(current, Boolean.TRUE.equals(save));
			else {
				if (skinAdjustment.takePreviewRequest()) applySkinAdjustmentPreview(current);
				if (skinAdjustment != null) skinAdjustment.draw();
			}
			return true;
		}
		return adjustmentWasOpen;
	}

	void finishSkinAdjustment(MainState current, boolean save) {
		if (skinAdjustment == null) return;
		var overlay = skinAdjustment;
		skinAdjustment = null;
		try {
			overlay.finish(save);
			if (save) PlayerConfig.write(config.getPlayerpath(), player);
		} finally {
			releaseSkinAdjustment(current, overlay);
		}
	}

	private void releaseSkinAdjustment(MainState current, SkinAdjustmentOverlay overlay) {
		input.setOverlayInput(false);
		updateInputProcessor(current);
		adjustmentClosed.run();
		overlay.dispose();
	}

	private void applySkinAdjustmentPreview(MainState current) {
		var overlay = skinAdjustment;
		var target = overlay.previewSkin();
		if (!(current instanceof BMSPlayer play) || !play.canPreviewSkin()
				|| !play.applySkinPreview(target, target == null ? overlay.previewProperties() : null)) {
			overlay.previewFailed();
			return;
		}
		skinAdjustment = null;
		try {
			PlayerConfig.write(config.getPlayerpath(), player);
		} finally {
			releaseSkinAdjustment(current, overlay);
		}
	}

	/** 選曲画面で選んだ譜面、またはリザルトの譜面の画面を開く。 / Opens it for the selected chart or the chart of the result. */
	void openFavoriteReview(MainState current) {
		if (favoriteOverlay != null || skinAdjustment != null) return;
		SongData song = null; int lnmode = 0;
		if (current instanceof MusicSelector select && select.getSelectedBar() instanceof SongBar bar && bar.existsSong()) {
			song = bar.getSongData(); lnmode = reviewLnMode.applyAsInt(song);
		} else if (current instanceof MusicResult result) {
			var target = result.getEditableLevelReview();
			if (target != null) { song = target.song(); lnmode = target.lnmode(); }
		}
		if (song == null || song.getSha256() == null || song.getSha256().isEmpty()) return;
		favoriteOverlay = new FavoriteReviewOverlay(current, song, lnmode, favoriteSync, config.getSystemfontpath());
		input.setOverlayInput(true); updateInputProcessor(current);
		if (Gdx.input.isCursorCatched()) Gdx.input.setCursorCatched(false);
	}

	/** ほかの画面へ移っていれば閉じる。 / Closes it when the screen it was opened on is gone. */
	void closeFavoriteReviewOfOthers(MainState current) {
		if (favoriteOverlay != null && favoriteOverlay.owner() != current) closeFavoriteReview(current);
	}

	void closeFavoriteReview(MainState current) {
		if (favoriteOverlay == null) return;
		favoriteOverlay.close(); favoriteOverlay = null;
		input.setOverlayInput(false); updateInputProcessor(current);
	}
}
