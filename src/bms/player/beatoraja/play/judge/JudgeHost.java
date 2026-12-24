package bms.player.beatoraja.play.judge;

import bms.model.Note;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.play.LaneProperty;

/**
 * 判定がプレイ画面から使うもの。
 *
 * <p>判定のクラスはこれだけを通して画面とやり取りし、画面の実装({@link BMSPlayer})を参照しない。
 */
public interface JudgeHost {

	TimerManager getTimer();

	BMSPlayerInputProcessor getInputProcessor();

	LaneProperty getLaneProperty();

	/** 判定に使うプレイヤー設定。リプレイでは記録したときの設定 */
	PlayerConfig getScoringConfig();

	// ゲージ

	AbstractGrooveGauge getGauge();

	/** @param player 0:1P 1:2P */
	AbstractGrooveGauge getGauge(int player);

	// 音

	AudioDriver getKeysoundDriver();

	float getKeyVolume();

	// 判定の表示

	/** 1P と 2P を分けて判定する BATTLE か */
	boolean isBattle();

	/** スキンが判定を表示する領域の数。プレイスキンがなければ 0 */
	int getJudgeRegions();

	/** ボムを出す判定の下限(0:PG, 1:GR, ...) */
	int getBombJudge();

	/** レーンのキービームを光らせる */
	void lightKeyBeam(int lane);

	/** オートプレイで、このノーツを押すか */
	boolean autoplayPresses(Note note);

	// 判定の結果

	/** 1 つの判定を、ゲージやスコアの表示に反映する */
	void update(int judge, long time);

	/** BATTLE の 2P の 1 つの判定を反映する */
	void updateBattle2P(int judge, long time);
}
