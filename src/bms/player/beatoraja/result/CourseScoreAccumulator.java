package bms.player.beatoraja.result;

import static bms.player.beatoraja.ClearType.*;

import java.util.stream.Stream;

import bms.model.BMSModel;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.ScoreData;

/**
 * コースの1曲ごとの結果を、{@link PlayerResource} が持つコースのスコアへ足す。
 *
 * Adds the result of each chart in a course to the course score kept in {@link PlayerResource}.
 */
final class CourseScoreAccumulator {

	private CourseScoreAccumulator() {
	}

	/**
	 * 今の曲の結果を足し、コースのクリアランプを決める。 / Adds the current chart and decides the course clear lamp.
	 *
	 * @return コースのスコア / the course score
	 */
	static ScoreData add(PlayerResource resource, ScoreData score) {
		if (score.getClear() == Failed.id) {
			score.setClear(NoPlay.id);
		}
		ScoreData cscore = resource.getCourseScoreData();
		if (cscore == null) {
			cscore = start(resource, score);
			resource.setCourseScoreData(cscore);
		}
		cscore.setPassnotes(cscore.getPassnotes() + score.getPassnotes());
		cscore.setEpg(cscore.getEpg() + score.getEpg());
		cscore.setLpg(cscore.getLpg() + score.getLpg());
		cscore.setEgr(cscore.getEgr() + score.getEgr());
		cscore.setLgr(cscore.getLgr() + score.getLgr());
		cscore.setEgd(cscore.getEgd() + score.getEgd());
		cscore.setLgd(cscore.getLgd() + score.getLgd());
		cscore.setEbd(cscore.getEbd() + score.getEbd());
		cscore.setLbd(cscore.getLbd() + score.getLbd());
		cscore.setEpr(cscore.getEpr() + score.getEpr());
		cscore.setLpr(cscore.getLpr() + score.getLpr());
		cscore.setEms(cscore.getEms() + score.getEms());
		cscore.setLms(cscore.getLms() + score.getLms());
		cscore.setMinbp(cscore.getMinbp() + score.getMinbp());
		cscore.setTotalDuration(cscore.getTotalDuration() + score.getTotalDuration());
		cscore.addPlaytime(score.getPlaytime());
		updateClear(resource, cscore);
		return cscore;
	}

	private static ScoreData start(PlayerResource resource, ScoreData score) {
		ScoreData cscore = new ScoreData();
		cscore.setMinbp(0);
		cscore.setPlaytime(0);
		cscore.setNotes(totalNotes(resource));
		cscore.setDeviceType(score.getDeviceType());
		cscore.setOption(score.getOption());
		cscore.setJudgeAlgorithm(score.getJudgeAlgorithm());
		cscore.setRule(score.getRule());
		return cscore;
	}

	private static void updateClear(PlayerResource resource, ScoreData cscore) {
		if (resource.getGauge()[resource.getGrooveGauge().getType()].peek() > 0) {
			if (resource.getAssist() > 0) {
				if(resource.getAssist() == 1 && cscore.getClear() != AssistEasy.id) cscore.setClear(LightAssistEasy.id);
				else cscore.setClear(AssistEasy.id);
			} else if(!(cscore.getClear() == LightAssistEasy.id || cscore.getClear() == AssistEasy.id)) {
				if(resource.getCourseIndex() == resource.getCourseBMSModels().length - 1) {
					if (totalNotes(resource) == resource.getMaxcombo()) {
						if (cscore.getJudgeCount(2) == 0) {
							if (cscore.getJudgeCount(1) == 0) {
								cscore.setClear(Max.id);
							} else {
								cscore.setClear(Perfect.id);
							}
						} else {
							cscore.setClear(FullCombo.id);
						}
					} else {
						cscore.setClear(resource.getGrooveGauge().getClearType().id);
					}
				}
			}
		} else {
			cscore.setClear(Failed.id);

			boolean b = false;
			// 残りの曲がある場合はtotalnotesをBPに加算する
			for (BMSModel m : resource.getCourseBMSModels()) {
				if (b) {
					cscore.setMinbp(cscore.getMinbp() + m.getTotalNotes());
				}
				if (m == resource.getBMSModel()) {
					b = true;
				}
			}
		}
	}

	/** スコアのない曲。途中で終わったものとして数える。 / A chart without a score counts as failed. */
	static void addUnscoredChart(PlayerResource resource) {
		final ScoreData cscore = resource.getCourseScoreData();
		if (cscore != null) {
			cscore.setMinbp(cscore.getMinbp() + resource.getBMSModel().getTotalNotes());
			cscore.setClear(Failed.id);
		}
	}

	/** 未達曲のノーツをPOORとして加算する。 / Counts the notes of the charts not reached as POOR. */
	static void addUnplayedCharts(PlayerResource resource) {
		final ScoreData cscore = resource.getCourseScoreData();
		final BMSModel[] models = resource.getCourseBMSModels();
		for (int i = resource.getCourseGauge().size; i < models.length; i++) {
			cscore.setMinbp(cscore.getMinbp() + models[i].getTotalNotes());
			cscore.setTotalDuration(cscore.getTotalDuration() + 1000000L * models[i].getTotalNotes());
		}
	}

	private static int totalNotes(PlayerResource resource) {
		return Stream.of(resource.getCourseBMSModels()).mapToInt(BMSModel::getTotalNotes).sum();
	}
}
