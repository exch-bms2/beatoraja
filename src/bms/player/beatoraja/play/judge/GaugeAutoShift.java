package bms.player.beatoraja.play.judge;

import bms.player.beatoraja.PlayerConfig;

/**
 * GAUGE AUTO SHIFT の設定に従ったゲージの切り替え。プレイ画面と副判定が使う
 */
public final class GaugeAutoShift {

	private GaugeAutoShift() {
	}

	/**
	 * @param failureForClosure 切り替えない設定のときに閉店にするか
	 * @return 閉店にするか。切り替える設定なら常に false
	 */
	public static boolean update(AbstractGrooveGauge gauge, PlayerConfig config, boolean failureForClosure) {
		if (gauge instanceof AngolmoisGrooveGauge) return failureForClosure;
		final int autoShift = config.getGaugeAutoShift();
		switch (autoShift) {
			case PlayerConfig.GAUGEAUTOSHIFT_NONE:
				return failureForClosure;
			case PlayerConfig.GAUGEAUTOSHIFT_SURVIVAL_TO_GROOVE:
				if (!gauge.isCourseGauge() && gauge.isFailed()) {
					gauge.setType(GrooveGauge.NORMAL);
				}
				break;
			case PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR:
			case PlayerConfig.GAUGEAUTOSHIFT_SELECT_TO_UNDER:
				gauge.selectAutoShiftGauge(config.getGauge(), config.getBottomShiftableGauge(),
						autoShift == PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR);
				break;
			default:
				break;
		}
		return false;
	}
}
