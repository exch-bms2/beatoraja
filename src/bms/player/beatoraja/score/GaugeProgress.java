package bms.player.beatoraja.score;

/**
 * クリアランプにどこまで近づいたかを表す、1プレイまたは自己最高の記録。記録がない項目は null。
 *
 * How close a play, or the personal best, came to each clear lamp. Null means no record.
 *
 * @param notes         総ノーツ数 / total notes
 * @param assistEasy    ASSIST EASY ゲージの最終残量(%) / final value of the gauge
 * @param easy          EASY ゲージの最終残量(%) / final value of the gauge
 * @param normal        NORMAL ゲージの最終残量(%) / final value of the gauge
 * @param hard          HARD ゲージが尽きるまで、またはプレイが終わるまでに判定したノーツ数 / notes judged until the gauge ran out or the play ended
 * @param exhard        EX HARD ゲージについて、hard と同じ / the same for the EX HARD gauge
 * @param possibleClear どのゲージを選んでいても取れていた、最上位のクリアタイプの ID / ID of the best clear type any gauge would have given
 */
public record GaugeProgress(int notes, Float assistEasy, Float easy, Float normal, Integer hard, Integer exhard,
		Integer possibleClear) {
}
