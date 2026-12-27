package bms.player.beatoraja;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.logging.Logger;

import com.badlogic.gdx.utils.*;

import bms.model.*;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.TableData.TableFolder;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.bga.BGAProcessor;
import bms.player.beatoraja.song.ResourceCheckTask;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;
import bms.player.beatoraja.play.judge.GaugeConditions;
import bms.player.beatoraja.score.PlayerData;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.table.TableDataAccessor;

/**
 * プレイヤーのコンポーネント間でデータをやり取りするためのクラス
 *
 * @author exch
 */
public final class PlayerResource {
	
	/**
	 * 選曲中のBMS
	 */
	private BMSModel model;
	/** Original resource of {@link #model}; it also supplies random re-decodes. */
	private SongResource chartResource;
	private BMSPlayerRule.ChartParameters chartRuleParameters;
	
	private long marginTime;
	/**
	 * 選択中のBMSの情報
	 */
	private SongData songdata;
	/**
	 * BMSModelの元々のモード
	 */
	private bms.model.Mode orgmode;

	private PlayerData playerdata = new PlayerData();

	private Config config;
	private PlayerConfig pconfig;
	private PlayerConfig scoringConfig;
	private bms.player.beatoraja.play.JudgeAlgorithm scoringJudgeAlgorithm;
	public bms.player.beatoraja.play.JudgeAlgorithm getScoringJudgeAlgorithm() {
		return scoringJudgeAlgorithm != null ? scoringJudgeAlgorithm : bms.player.beatoraja.play.JudgeAlgorithm.valueOf(
				pconfig.getPlayConfig(orgmode != null ? orgmode : model.getMode()).getPlayconfig().getJudgetype());
	}
	public void setScoringJudgeAlgorithm(bms.player.beatoraja.play.JudgeAlgorithm algorithm) { scoringJudgeAlgorithm = algorithm; }
	public PlayerConfig getScoringConfig() { return scoringConfig != null ? scoringConfig : pconfig; }
	public void setScoringSettings(ReplayData.ScoringSettings settings, int gauge) {
		scoringConfig = settings != null ? PlayerConfig.ofScoringSettings(settings, gauge) : null;
	}
	private PlaySide playSide = PlaySide.P1;

	public void setPlaySide(PlaySide side) {
		playSide = side != null ? side : PlaySide.P1;
	}

	public PlaySide getPlaySide() {
		return pconfig.isIndependentPlaySides() && mode != null && mode.mode != BMSPlayerMode.Mode.REPLAY
				&& model != null && PlaySide.supports(model.getMode()) && playSide == PlaySide.P2 ? PlaySide.P2 : PlaySide.P1;
	}
	/**
	 * プレイモード
	 */
	private BMSPlayerMode mode;
	
	private BMSResource bmsresource;

	/**
	 * スコア
	 */
	private ScoreData score;
	private List<AlternateResultScore> alternateResultScores = List.of();
	private java.util.Map<String, TimingData> scoringTimings;
	public record TimingData(int[] timings, int[] judgeArea) {
		public TimingData { timings = timings.clone(); judgeArea = judgeArea.clone(); }
		@Override public int[] timings() { return timings.clone(); }
		@Override public int[] judgeArea() { return judgeArea.clone(); }
	}
	public void setScoringTiming(String rule, TimingData timing) {
		if (scoringTimings == null) scoringTimings = new java.util.HashMap<>();
		scoringTimings.put(rule, timing);
	}
	public TimingData getScoringTiming(String rule) { return scoringTimings != null ? scoringTimings.get(rule) : null; }
	/** BATTLE の 2P の判定のズレ。BATTLE でなければ null / Timings of 2P in BATTLE, or null */
	private TimingData battleTiming;
	public void setBattleTiming(TimingData timing) { battleTiming = timing; }
	public TimingData getBattleTiming() { return battleTiming; }
	private bms.player.beatoraja.play.PrimaryScoringSelection primaryScoringSelection;

	public bms.player.beatoraja.play.PrimaryScoringSelection getPrimaryScoringSelection() {
		return primaryScoringSelection != null ? primaryScoringSelection : bms.player.beatoraja.play.PrimaryScoringSelection.standard();
	}
	public void setPrimaryScoringSelection(bms.player.beatoraja.play.PrimaryScoringSelection selection) { primaryScoringSelection = selection; }
	/** コース全体で使う判定方式。コースを始めるときに決め、曲ごとには変えない。決めていなければ null / The rule frozen for the whole course, or null */
	private bms.player.beatoraja.play.PrimaryScoringSelection courseScoring;
	public bms.player.beatoraja.play.PrimaryScoringSelection getCourseScoring() { return courseScoring; }
	public void setCourseScoring(bms.player.beatoraja.play.PrimaryScoringSelection scoring) { courseScoring = scoring; }
	/**
	 * ライバルスコア
	 */
	private ScoreData rscore;
	/**
	 * ターゲットスコア
	 */
	private ScoreData tscore;
	
	private RankingData ranking;
	/**
	 * スコア更新するかどうか
	 */
	private boolean updateScore = true;
	private java.util.Map<bms.player.beatoraja.play.SecondaryScoringRule, bms.player.beatoraja.play.ScoringEligibility> scoringEligibility;
	public void setScoringEligibility(bms.player.beatoraja.play.SecondaryScoringRule rule, bms.player.beatoraja.play.ScoringEligibility eligibility) {
		if (scoringEligibility == null) scoringEligibility = new java.util.EnumMap<>(bms.player.beatoraja.play.SecondaryScoringRule.class);
		scoringEligibility.put(rule, eligibility);
	}
	public bms.player.beatoraja.play.ScoringEligibility getScoringEligibility(bms.player.beatoraja.play.SecondaryScoringRule rule) {
		var value = scoringEligibility != null ? scoringEligibility.get(rule) : null;
		return value != null ? value : new bms.player.beatoraja.play.ScoringEligibility(updateScore, assist);
	}
	private boolean updateCourseScore = true;
	private AbstractGrooveGauge grooveGauge;
	/**
	 * ゲージの遷移ログ
	 */
	private FloatArray[] gauge;
	/**
	 * BATTLE の 2P のゲージ。BATTLE でなければ null
	 */
	private AbstractGrooveGauge battleGrooveGauge;
	/**
	 * BATTLE の 2P のゲージの遷移ログ。BATTLE でなければ null
	 */
	private FloatArray[] battleGauge;

	private ReplayData replay;
	
	private ReplayData chartOption;

	private Path[] bmsPaths;
	private boolean loop;
	
	/**
	 * コース
	 */
	private CourseData coursedata;
	/**
	 * コースのBMSモデル
	 */
	private BMSModel[] course;
	/**
	 * コース何曲目
	 */
	private int courseindex;
	/**
	 * コースゲージ履歴
	 */
	private Array<FloatArray[]> coursegauge = new Array<FloatArray[]>();

	private Array<ReplayData> courseReplay = new Array<ReplayData>();
	/**
	 * コーススコア
	 */
	private ScoreData cscore;
	private int[][] courseTimingDistributions;
	/**
	 * コンボ数。コースプレイ時の引継ぎに使用
	 */
	private int combo;
	/**
	 * 最大コンボ数。コースプレイ時の引継ぎに使用
	 */
	private int maxcombo;
	/**
	 * 元々のゲージオプション
	 */
	private int orgGaugeOption = 0;

	private int assist = 0;

	/**
	 * 現在プレイしている楽曲を含む難易度表とレベル
	 */
	private String tablename = "";
	private String tablelevel = "";
	private String tablefull;

	/** Receives play-time resource check corrections; may be null. */
	private SongDatabaseAccessor songDatabase;

	public void setSongDatabase(SongDatabaseAccessor songDatabase) {
		this.songDatabase = songDatabase;
	}

	public PlayerResource(AudioDriver audio, Config config, PlayerConfig pconfig) {
		this.config = config;
		this.pconfig = pconfig;
		this.bmsresource = new BMSResource(audio, config, pconfig);
		this.orgGaugeOption = pconfig.getGauge();
	}

	public void clear() {
		scoringJudgeAlgorithm = null;
		scoringConfig = null;
		primaryScoringSelection = null;
		courseScoring = null;
		scoringEligibility = null;
		scoringTimings = null;
		battleTiming = null;
		course = null;
		courseindex = 0;
		cscore = null;
		courseTimingDistributions = null;
		score = null;
		alternateResultScores = List.of();
//		rscore = null;
		tscore = null;
		gauge = null;
		battleGauge = null;
		battleGrooveGauge = null;
		courseReplay.clear();
		coursegauge.clear();
		combo = 0;
		maxcombo = 0;
		bmsPaths = null;
		setTablename("");
		setTablelevel("");
	}

	public boolean setBMSFile(final Path f, BMSPlayerMode mode) {
		scoringTimings = null;
		battleTiming = null;
		primaryScoringSelection = null;
		alternateResultScores = List.of();
		// TODO play mode, リプレイデータでの読み込み分岐をここで行う
		this.mode = mode;
		replay = new ReplayData();
		chartResource = SongResources.fromPath(f);
		model = loadBMSModel(new ChartInformation(chartSource(chartResource), pconfig.getLnmode(), null), true);
		if (model == null) {
			Logger.getGlobal().warning("楽曲が存在しないか、解析時にエラーが発生しました:" + f.toString());
			return false;
		}
		if (model.getAllTimeLines().length == 0) {
			return false;
		}

		orgmode = model.getMode();
		bmsresource.setBMSFile(model, chartResource, config, mode);
		final boolean registered = songdata != null;
		if(songdata != null) {
			songdata.setBMSModel(model);
		} else {
			songdata = new SongData(model, false);			
		}
		ResourceCheckTask.start(songdata, model, chartResource, registered ? songDatabase : null);
		// TODO 選曲の時点で表名、フォルダ名を補完しておきたい
		if(tablename.length() == 0 || courseindex != 0){
			setTableinfo();
		}
		return true;
	}

	public BMSModel loadBMSModel(Path f, int lnmode) {
		return loadBMSModel(SongResources.fromPath(f), lnmode);
	}

	public BMSModel loadBMSModel(SongResource resource, int lnmode) {
		return loadBMSModel(new ChartInformation(chartSource(resource), lnmode, null));
	}

	public BMSModel loadBMSModel(int[] selectedRandom) {
		if(model != null) {
			if (chartResource != null) {
				return loadBMSModel(new ChartInformation(chartSource(chartResource),
						model.getChartInformation().lntype, selectedRandom), true);
			}
			ChartInformation info = model.getChartInformation();
			return loadBMSModel(new ChartInformation(info.path, info.lntype, selectedRandom), true);
		}
		return null;
	}

	public BMSModel loadBMSModel(ChartInformation info) {
		return loadBMSModel(info, false);
	}

	private BMSModel loadBMSModel(ChartInformation info, boolean forPlay) {
		if (forPlay) chartRuleParameters = null;
		ChartDecoder decoder = info.source != null ? ChartDecoder.getDecoder(info.source) : ChartDecoder.getDecoder(info.path);
		if(decoder == null) {
			return null;
		}
		BMSModel model = decoder.decode(info);
		if (model == null) {
			return null;
		}
		if ((!forPlay || mode != null && mode.mode != BMSPlayerMode.Mode.REPLAY) && info.selectedRandoms == null) {
			var plan = pconfig.getChartScoringPlan(model.getSHA256());
			plan.adopt(model);
			model = plan.decode(decoder, info);
			if (model == null) return null;
		}

		if (forPlay && decoder instanceof BMSDecoder) chartRuleParameters = BMSPlayerRule.ChartParameters.fromBms(model);
		// 選曲画面のノーツ分布用の読み込みは別スレッドで行われ、プレイする譜面の値を上書きしてはならない。
		// The note graph of the selection screen loads charts in the background; that must not replace the margin of the chart to play.
		final long startMargin = BMSModelUtils.setStartNoteTime(model, 1000);
		if (forPlay) marginTime = startMargin;
		BMSPlayerRule.validate(model);

		// 地雷ノートに爆発音が定義されていない場合、デフォルト爆発音をセットする
		final int lanes = model.getMode().key;
		final int wavcount = model.getWavList().length;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < lanes; i++) {
				final Note n = tl.getNote(i);
				if (n != null) {
					if (n instanceof MineNote && n.getWav() < 0) {
						n.setWav(wavcount);
					}
				}
			}
		}

		return model;
	}

	/** The state a new gauge starts from. */
	public GaugeConditions getGaugeConditions() {
		return new GaugeConditions(getChartRuleParameters(), getCourseBMSModels() != null ? getConstraint() : null, getGauge());
	}

	public BMSPlayerRule.ChartParameters getChartRuleParameters() {
		return chartRuleParameters;
	}

	private static ChartSource chartSource(SongResource resource) {
		return new ChartSource() {
			@Override
			public String location() {
				return resource.displayPath();
			}

			@Override
			public java.io.InputStream openStream() throws java.io.IOException {
				return resource.openStream();
			}
		};
	}

	/**
	 * ファイルから読み込まずに譜面を設定する。スキンプレビューのデモ画面が、メモリ上で作った譜面を使うためのもの
	 */
	public void setBMSModel(BMSModel model) {
		this.model = model;
		this.orgmode = model != null ? model.getMode() : null;
	}

	public BMSModel getBMSModel() {
		return model;
	}
	
	public long getMarginTime() {
		return marginTime;
	}

	public BMSPlayerMode getPlayMode() {
		return mode;
	}

	public void setPlayMode(BMSPlayerMode mode) {
		this.mode = mode;
	}

	public Config getConfig() {
		return config;
	}

	public PlayerConfig getPlayerConfig() {
		return pconfig;
	}

	public BGAProcessor getBGAManager() {
		return bmsresource.getBGAProcessor();
	}

	public boolean mediaLoadFinished() {
		return bmsresource.mediaLoadFinished();
	}

	public ScoreData getScoreData() {
		return score;
	}

	public record AlternateResultScore(String ruleId, String ruleName, ScoreData score, ScoreData previousBest,
			GaugeHistory gaugeHistory, boolean completed) {
		public AlternateResultScore(String ruleId, String ruleName, ScoreData score, ScoreData previousBest, GaugeHistory gaugeHistory) {
			this(ruleId, ruleName, score, previousBest, gaugeHistory,
					score != null && score.getNotes() > 0 && score.getPassnotes() == score.getNotes());
		}
	}

	/** Samples transferred to the result screen after the judgment thread has stopped. */
	public record GaugeHistory(AbstractGrooveGauge gauge, FloatArray[] values, LongArray timesUs, long durationUs) {}

	public List<AlternateResultScore> getAlternateResultScores() {
		return alternateResultScores == null ? List.of() : alternateResultScores;
	}

	public void setAlternateResultScores(List<AlternateResultScore> scores) {
		alternateResultScores = List.copyOf(scores);
	}

	public void setScoreData(ScoreData score) {
		this.score = score;
	}

	public ScoreData getRivalScoreData() {
		return rscore;
	}

	public void setRivalScoreData(ScoreData rscore) {
		this.rscore = rscore;
	}
	
	public ScoreData getTargetScoreData() {
		return tscore;
	}

	public void setTargetScoreData(ScoreData tscore) {
		this.tscore = tscore;
	}
	
	public RankingData getRankingData() {
		return ranking;
	}
	
	public void setRankingData(RankingData ranking) {
		this.ranking = ranking;
	}
	
	public boolean setCourseBMSFiles(Path[] files) {
		if (files == null || files.length == 0) return false;
		Array<BMSModel> models = new Array();
		for (Path f : files) {
			BMSModel model = loadBMSModel(f, pconfig.getLnmode());
			if (model == null) {
				return false;
			}
			models.add(model);
		}
		course = models.toArray(BMSModel.class);
		courseindex = 0;
		updateCourseScore = true;
		return true;
	}

	/**
	 * ファイルから読み込まずにコースの譜面を設定する(スキンプレビュー用)
	 */
	public void setCourseBMSModels(BMSModel[] models) {
		course = models;
		courseindex = 0;
		courseTimingDistributions = null;
	}

	public BMSModel[] getCourseBMSModels() {
		return course;
	}

	public void setAutoPlaySongs(Path[] paths, boolean loop) {
		this.bmsPaths = paths;
		courseindex = 0;
		this.loop = loop;
	}
	
	public boolean nextSong() {
		if (bmsPaths == null) return false;
		// Try each entry at most once, including when every file in a loop has disappeared.
		for (int remaining = bmsPaths.length; remaining > 0; remaining--) {
			if (courseindex >= bmsPaths.length) {
				if (!loop) return false;
				courseindex = 0;
			}
			songdata = null;
			if (setBMSFile(bmsPaths[courseindex++], BMSPlayerMode.AUTOPLAY)) return true;
		}
		return false;
	}
	
	public boolean nextCourse() {
		if (course == null || courseindex >= course.length) return false;
		if (++courseindex == course.length) return false;
		songdata = null;
		if (!setBMSFile(Paths.get(course[courseindex].getPath()), mode)) {
			// 前の曲のまま始めない。MainController が選曲画面へ戻す。 / Never replay the previous chart; MainController returns to selection.
			model = null;
		}
		return true;
	}

	public int getCourseIndex() {
		return courseindex;
	}

	public void reloadBMSFile() {
		if (model != null) {
			SongResource source = SongResources.fromPath(Paths.get(model.getPath()));
			model = loadBMSModel(new ChartInformation(chartSource(source), pconfig.getLnmode(), null), true);
		}
		final String name = tablename;
		final String lev = tablelevel;
		clear();
		tablename = name;
		tablelevel = lev;
	}

	public FloatArray[] getGauge() {
		return gauge;
	}

	public void setGauge(FloatArray[] gauge) {
		this.gauge = gauge;
	}

	/**
	 * BATTLE の 2P のゲージの遷移ログ。BATTLE でなければ null
	 */
	public FloatArray[] getBattleGauge() {
		return battleGauge;
	}

	/**
	 * BATTLE の 2P のゲージ。BATTLE でなければ null
	 */
	public AbstractGrooveGauge getBattleGrooveGauge() {
		return battleGrooveGauge;
	}

	/**
	 * BATTLE の 2P のゲージとその遷移ログを設定する。BATTLE でなければ両方 null
	 */
	public void setBattleGauge(AbstractGrooveGauge gauge, FloatArray[] log) {
		this.battleGrooveGauge = gauge;
		this.battleGauge = log;
	}

	public AbstractGrooveGauge getGrooveGauge() {
		return grooveGauge;
	}

	public void setGrooveGauge(AbstractGrooveGauge grooveGauge) {
		this.grooveGauge = grooveGauge;
	}

	public ReplayData getReplayData() {
		return replay;
	}

	public void setReplayData(ReplayData replay) {
		this.replay = replay;
	}

	public ScoreData getCourseScoreData() {
		return cscore;
	}

	public void setCourseScoreData(ScoreData cscore) {
		this.cscore = cscore;
	}

	public void setCourseTimingDistribution(int[] distribution) {
		if (course == null || courseindex < 0 || courseindex >= course.length) return;
		if (courseTimingDistributions == null || courseTimingDistributions.length != course.length) {
			courseTimingDistributions = new int[course.length][];
		}
		courseTimingDistributions[courseindex] = distribution.clone();
	}

	public int[] getCourseTimingDistribution() {
		int[] total = null;
		if (courseTimingDistributions != null) {
			for (int[] distribution : courseTimingDistributions) {
				if (distribution == null) continue;
				if (total == null) total = new int[distribution.length];
				for (int i = 0; i < total.length; i++) total[i] += distribution[i];
			}
		}
		return total;
	}

	public boolean isUpdateScore() {
		return updateScore;
	}

	public void setUpdateScore(boolean b) {
		this.updateScore = b;
	}

	public boolean isUpdateCourseScore() {
		return updateCourseScore;
	}

	public void setUpdateCourseScore(boolean updateCourseScore) {
		this.updateCourseScore = updateCourseScore;
	}

	public CourseData getCourseData() {
		return coursedata;
	}

	public void setCourseData(CourseData coursedata) {
		this.coursedata = coursedata;
	}
	
	public String getCoursetitle() {
		return coursedata != null ? coursedata.getName() : null;
	}
	
	public CourseDataConstraint[] getConstraint() {
		return coursedata != null ? coursedata.getConstraint() : new CourseDataConstraint[0];
	}

	public ReplayData[] getCourseReplay() {
		return courseReplay.toArray(ReplayData.class);
	}

	/** 今の曲のコースリプレイ。途中で終わったコースのリプレイなど、この曲の分が無ければ null / Replay of the current course song, or null */
	public ReplayData getCurrentCourseReplay() {
		return courseindex >= 0 && courseindex < courseReplay.size ? courseReplay.get(courseindex) : null;
	}

	public void addCourseReplay(ReplayData rd) {
		courseReplay.add(rd);
	}

	public Array<FloatArray[]> getCourseGauge() {
		return coursegauge;
	}

	public void addCourseGauge(FloatArray[] gauge) {
		coursegauge.add(gauge);
	}

	public int getCombo() {
		return combo;
	}

	public void setCombo(int combo) {
		this.combo = combo;
	}

	public int getMaxcombo() {
		return maxcombo;
	}

	public void setMaxcombo(int maxcombo) {
		this.maxcombo = maxcombo;
	}

	public void dispose() {
		if(bmsresource != null) {
			bmsresource.dispose();
			bmsresource = null;
		}
	}

	public SongData getSongdata() {
		return songdata;
	}

	public void setSongdata(SongData songdata) {
		this.songdata = songdata;
	}

	public BMSResource getBMSResource() {
		return bmsresource;
	}
	
	public int getOrgGaugeOption() {
		return orgGaugeOption;
	}

	public void setOrgGaugeOption(int orgGaugeOption) {
		this.orgGaugeOption = orgGaugeOption;
	}

	public int getAssist() {
		return assist;
	}

	public void setAssist(int assist) {
		this.assist = assist;
	}

	public String getTablename() {
		return tablename;
	}

	public void setTablename(String tablename) {
		this.tablename = tablename;
		this.tablefull = null;
	}

	public String getTablelevel() {
		return tablelevel;
	}

	public void setTablelevel(String tablelevel) {
		this.tablelevel = tablelevel;
		this.tablefull = null;
	}

	public String getTableFullname() {
		if(tablefull == null) {
			tablefull = tablelevel + tablename;
		}
		return tablefull;
	}

	public PlayerData getPlayerData() {
		return playerdata;
	}

	public void setPlayerData(PlayerData playerdata) {
		this.playerdata = playerdata;
	}

	private void setTableinfo(){
		final String[] urls = this.getConfig().getTableURL();
		final TableDataAccessor tdaccessor = new TableDataAccessor(config.getTablepath());
		final TableData[] tds = tdaccessor.readAll();
		for(String url: urls){
			for(TableData td: tds){
				if(td.getUrl().equals(url)){
					final TableFolder[] tfs = td.getFolder();
					for(TableFolder tf: tfs){
						final SongData[] tss = tf.getSong();
						for(SongData ts: tss){
							if((ts.getMd5().length() != 0 && this.getSongdata().getMd5().length() != 0 &&
									ts.getMd5().equals(this.getSongdata().getMd5()))||
									(ts.getSha256().length() != 0 &&
									ts.getSha256().equals(this.getSongdata().getSha256()))){
								setTablename(td.getName());
								setTablelevel(tf.getName());
								return;
							}
						}
					}
				}
			}
		}
		setTablename("");
		setTablelevel("");
	}

	public ReplayData getChartOption() {
		return chartOption;
	}

	public void setChartOption(ReplayData chartOption) {
		this.chartOption = chartOption;
	}

	public bms.model.Mode getOriginalMode() {
		return orgmode;
	}

	public void setOriginalMode(bms.model.Mode orgmode) {
		this.orgmode = orgmode;
	}
}
