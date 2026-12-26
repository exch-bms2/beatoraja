package bms.player.beatoraja.play.skin;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.judge.GaugeProperty.GaugeElementProperty;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.MusicResult;

import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.*;

import java.util.Optional;

import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.FloatArray;

/**
 * ゲージオブジェクト
 *
 * @author exch
 */
public final class SkinGauge extends SkinObject {

	/**
	 * イメージ
	 */
	private final SkinSourceSet image;
	/**
	 * アニメーションの種類
	 */
	private final int animationType;
	/**
	 * アニメーションの種類:ランダム
	 */	
	public static final int ANIMATION_RANDOM = 0;
	/**
	 * アニメーションの種類:増加
	 */	
	public static final int ANIMATION_INCLEASE = 1;
	/**
	 * アニメーションの種類:減少
	 */	
	public static final int ANIMATION_DECLEASE = 2;
	/**
	 * アニメーションの種類:点滅
	 */	
	public static final int ANIMATION_FLICKERING = 3;
	
	/**
	 * アニメーションする範囲
	 */
	private final int animationRange;
	/**
	 * アニメーション間隔(ms)
	 */
	private final long duration;
	/**
	 * ゲージの粒の数
	 */
	private int parts = 50;

	private int animation;
	private long atime;

	private float value;
	private int type;
	private float max;
	private float border;
	
	private TextureRegion[] images;

	/**
	 * リザルト用 ゲージが0から最終値まで増える演出の開始時間(ms)
	 */
	private int starttime = 0;
	/**
	 * リザルト用 ゲージが0から最終値まで増える演出の終了時間(ms)
	 */
	private int endtime = 500;

	/**
	 * 譜面オプションによるプレイモード変更時にボーダーが丁度割り切れるゲージ粒数になっているかがチェック済みかどうか
	 */
	private boolean isCheckedModeChanged = false;
	/**
	 * 表示するゲージのプレイヤー側 0:1P 1:2P。BATTLE 以外では 2P も 1P のゲージを表示する(battleOnly なら表示しない)
	 */
	private int player = 0;
	private boolean battleOnly = false;

	/**
	 * 表示するゲージのプレイヤー側(LR2 の #SRC_GROOVEGAUGE の index) 0:1P 1:2P
	 */
	public void setPlayer(int player) {
		this.player = player == 1 ? 1 : 0;
	}

	/** BATTLE 以外では表示しない */
	public void setBattleOnly(boolean battleOnly) {
		this.battleOnly = battleOnly;
	}

	public int getPlayer() {
		return player;
	}

	public SkinGauge(TextureRegion[][] image, int timer, int cycle, int parts, int type, int range, int duration) {
		this.image = new SkinSourceImageSet(image, timer, cycle);
		this.parts = parts;
		this.animationType = type;
		this.animationRange = range;
		this.duration = duration;
	}

	@Override
	public void prepare(long time, MainState state) {
		super.prepare(time, state);
		AbstractGrooveGauge gauge = null;
		// リザルトの 2P は、BATTLE で 2P が終了時に使っていたゲージ
		final boolean result2P = player == 1 && state instanceof MusicResult result && result.isBattleResult()
				&& state.resource.getBattleGrooveGauge() != null && state.resource.getBattleGauge() != null;
		boolean battle = result2P;
		if(state instanceof BMSPlayer player) {
			gauge = player.getGauge(this.player);
			battle = player.isBattle();
		} else if(state instanceof AbstractResult result) {
			gauge = result2P ? state.resource.getBattleGrooveGauge() : result.getDisplayGauge();
		}
		if (gauge == null || battleOnly && !battle) {
			draw = false;
			return;
		}

		switch(animationType) {
			case ANIMATION_RANDOM -> {
				if (atime < time) {
					animation = (int) (Math.random() * (animationRange + 1));
					atime = time + duration;
				}
			}
			case ANIMATION_INCLEASE -> {
				if (atime < time) {
					animation = (animation + animationRange) % (animationRange + 1);
					atime = time + duration;
				}
			}
			case ANIMATION_DECLEASE -> {
				if (atime < time) {
					animation = (animation + 1) % (animationRange + 1);
					atime = time + duration;
				}
			}
			case ANIMATION_FLICKERING -> {
				animation = (int) (time % duration);
			}
		}

		//ボーダーが丁度割り切れるゲージ粒数に変更
		// TODO できれば起動時にやりたい
		if(!isCheckedModeChanged) {
			if(state.resource.getOriginalMode() != state.resource.getBMSModel().getMode()) {
				int setParts = parts;
				for(int type = 0; type < gauge.getGaugeTypeLength(); type++) {
					final GaugeElementProperty element = gauge.getGauge(type).getProperty();
					for(int i = parts; i <= element.max; i++) {
						if(element.border % (element.max / i) == 0) {
							setParts = Math.max(setParts, i);
							break;
						}
					}
				}
				parts = setParts;
			}
			isCheckedModeChanged = true;			
		}
		
		value = gauge.getValue();
		type = state instanceof AbstractResult && !result2P ? ((AbstractResult) state).getGaugeType() : gauge.getType();
		max = gauge.getGauge(type).getProperty().max;
		border = gauge.getGauge(type).getProperty().border;
		
		if(state instanceof AbstractResult) {
			PlayerResource resource = state.resource;
			FloatArray gaugeTransition;
			if(result2P) {
				gaugeTransition = resource.getBattleGauge()[type];
			} else if(state instanceof MusicResult result) {
				gaugeTransition = result.getDisplayGaugeSamples()[type];
			} else {
				gaugeTransition = resource.getCourseGauge().get(resource.getCourseGauge().size - 1)[type];
			}
			value = gaugeTransition.get(gaugeTransition.size - 1);
			if(time < starttime) {
				value = gauge.getGauge(type).getProperty().min;
			} else if(time >= starttime && time < endtime) {
				value = Math.min(value, Math.max(max * (time - starttime) / (endtime - starttime), gauge.getGauge(type).getProperty().min));
			}
		}
		
		images = image.getImages(time, state);
	}

	public void draw(SkinObjectRenderer sprite) {

		final int exgauge = (type >= CLASS ? type - 3 : type) * 6;
		final int notes = value > 0 ? Math.max(1 , (int) (value * parts / max)) : 0;
		sprite.setColor(color.r, color.g, color.b, color.a);
		sprite.setBlend(getBlend());
		sprite.setType(SkinObjectRenderer.TYPE_NORMAL);
		
		switch(animationType) {
			case ANIMATION_RANDOM, ANIMATION_INCLEASE, ANIMATION_DECLEASE -> {
				for (int i = 1; i <= parts; i++) {
					final float border = i * max / parts;
					sprite.draw(
						images[exgauge + (notes == i ? 4 : (notes - animation > i ? 0 : 2))
								+ (border < this.border ? 1 : 0)],
						region.x + region.width * (i - 1) / parts, region.y, region.width / parts, region.height);

				}		
			}
			case ANIMATION_FLICKERING -> {
				for (int i = 1; i <= parts; i++) {
					final float border = i * max / parts;
					sprite.draw(images[exgauge + (notes >= i ? 0 : 2) + (border < this.border ? 1 : 0)],
						region.x + region.width * (i - 1) / parts, region.y, region.width / parts, region.height);

					if(i == notes) {
						// レンダラー内部の Color 参照は退避せず、ゲージの元の RGBA 値から発光色を設定する。
						final float alpha = animation < duration / 2 ? animation / ((float) duration / 2 - 1) : ((duration - 1) - animation) / ((float) duration / 2 - 1);
						sprite.setColor(color.r, color.g, color.b, color.a * alpha);
						sprite.draw(images[exgauge + 4 + (border < this.border ? 1 : 0)],
							region.x + region.width * (i - 1) / parts, region.y, region.width / parts, region.height);
						// 後続の非点灯粒へ発光の透明度が残らないよう、元の値へ戻す。
						sprite.setColor(color.r, color.g, color.b, color.a);
					}
				}		
			}
		}
	}

	public void draw(SkinObjectRenderer sprite, long time, MainState state) {
		draw(sprite);
	}

	public int getAnimationType() {
		return animationType;
	}

	public int getAnimationRange() {
		return animationRange;
	}

	public final long getDuration() {
		return duration;
	}

	public final int getParts() {
		return parts;
	}

	public final void setParts(int parts) {
		this.parts = parts;
	}

	public void setStarttime(int starttime) {
		this.starttime = starttime;
	}

	public void setEndtime(int endtime) {
		this.endtime = endtime;
	}

	@Override
	public void dispose() {
		Optional.ofNullable(image).ifPresent(SkinSourceSet::dispose);
		setDisposed();
	}
}
