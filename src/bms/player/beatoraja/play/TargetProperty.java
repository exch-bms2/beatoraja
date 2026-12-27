package bms.player.beatoraja.play;

import java.util.Arrays;
import java.util.stream.Stream;

import bms.player.beatoraja.ir.IRScoreData;
import com.badlogic.gdx.Gdx;
import bms.player.beatoraja.result.MusicResult;
import com.badlogic.gdx.utils.Array;

import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.score.RivalDataAccessor.RivalData;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ir.RankingData;

/**
 * スコアターゲット
 * 
 * @author exch
 */
public abstract class TargetProperty {

    /** A response may only update the exact play and target that requested it. */
    record PendingTarget(GameContext main, bms.player.beatoraja.PlayerResource resource, bms.model.BMSModel model,
            bms.player.beatoraja.score.ReplayData replay, ScoreData target) {
        boolean active() {
            return main.getPlayerResource() == resource && resource.getBMSModel() == model && resource.getReplayData() == replay
                    && resource.getTargetScoreData() == target && resource.getPrimaryScoringSelection().isStandard();
        }
        boolean apply(Runnable update) {
            if (!active()) return false;
            update.run();
            return true;
        }
    }

    public static boolean isTargetAvailable(bms.player.beatoraja.MainState state) {
        if (state == null) return false;
        if (state instanceof bms.player.beatoraja.select.MusicSelector selector)
            return selector.getRival() != null && selector.canCompareRival();
        return state.resource.getTargetScoreData() != null
                && !(state instanceof bms.player.beatoraja.result.MusicResult result && result.isShowingSecondaryScore());
    }

	/**
	 * Target ID
	 */
	public final String id;
	
    /**
     * ターゲットスコア
     */
    protected final ScoreData targetScore = new ScoreData();
    protected ScoreData scoring;

    public ScoreData getTarget(GameContext main, ScoreData scoring) {
        this.scoring = scoring;
        return getTarget(main);
    }

    protected int maximum(GameContext main) {
        return scoring != null ? scoring.getRuleMaxScore() : songNotes(main) * 2;
    }

    protected void assignTarget(int value, GameContext main) {
        targetScore.setNotes(scoring != null ? scoring.getNotes() : songNotes(main));
        targetScore.setEpg(value / 2); targetScore.setEgr(value % 2);
        if (scoring != null && scoring.getNativeScore() >= 0) {
            targetScore.setNativeScore(value); targetScore.setNativeMaxScore(scoring.getRuleMaxScore());
        }
    }
    
    private static String[] targets = new String[0];
    private static String[] targetNames =  new String[0];
    
    public TargetProperty(String id) {
    	this.id = id;
    }
    
    public static String[] getTargets() {
        return targets;
    }
    
    public static String getTargetName(String target) {
    	for(int i = 0;i <targets.length;i++) {
    		if(targets[i].equals(target)) {
    			return targetNames[i];
    		}
    	}
        return "";
    }
    
    public static void setTargets(String[] s, GameContext main) {
    	if(s != null) {
    		targets = s;
    	}
    	targetNames = Stream.of(s).map(TargetProperty::getTargetProperty)
    			.map(target -> target != null ? target.getName(main) : "").toArray(String[]::new);
    }
    
    /** 並び順が変わっても同じライバルを指すターゲットID / A target ID that keeps naming the same rival when the order changes. */
    public static String rivalTargetId(String rivalKey) {
        return RivalTargetProperty.KEY_PREFIX + rivalKey;
    }

    /** @return ライバルの番号(0から)を指す旧形式のIDなら、その番号。違えば -1 / Index named by the former RIVAL_n form, or -1. */
    public static int legacyRivalIndex(String id) {
        return RivalTargetProperty.getTargetProperty(id) instanceof RivalTargetProperty rival ? rival.legacyIndex() : -1;
    }

    public static TargetProperty getTargetProperty(String id) {
    	TargetProperty target = StaticTargetProperty.getTargetProperty(id);
    	if(target == null) {
    		target = RivalTargetProperty.getTargetProperty(id);
    	}
    	if(target == null) {
    		target = InternetRankingTargetProperty.getTargetProperty(id);
    	}
    	if(target == null && "RANK_NEXT".equals(id)) {
    		target = new NextRankTargetProperty();
    	}
    	if(target == null) {
    		target = StaticTargetProperty.getTargetProperty("MAX");
    	}
    	return target;
    }

    protected int songNotes(GameContext main) {
        var resource = main.getPlayerResource();
        var model = resource.getBMSModel();
        return model != null ? model.getTotalNotes() : resource.getSongdata() != null ? resource.getSongdata().getNotes() : 0;
    }

    protected void resetTarget() {
        for (int judge = 0; judge < 6; judge++) {
            targetScore.addJudgeCount(judge, true, -targetScore.getJudgeCount(judge, true));
            targetScore.addJudgeCount(judge, false, -targetScore.getJudgeCount(judge, false));
        }
        targetScore.setNotes(0);
        targetScore.setCombo(0);
        targetScore.setMinbp(Integer.MAX_VALUE);
        targetScore.setOption(0);
        targetScore.setPlayer("NO DATA");
        targetScore.setNativeScore(-1);
        targetScore.setNativeMaxScore(-1);
    }

    protected void copyTargetJudgments(ScoreData source, int fallbackNotes) {
        copyJudgments(targetScore, source, fallbackNotes);
    }

    protected static void copyJudgments(ScoreData destination, ScoreData source, int fallbackNotes) {
        for (int judge = 0; judge < 6; judge++) {
            destination.addJudgeCount(judge, true, source.getJudgeCount(judge, true) - destination.getJudgeCount(judge, true));
            destination.addJudgeCount(judge, false, source.getJudgeCount(judge, false) - destination.getJudgeCount(judge, false));
        }
        destination.setNotes(source.getNotes() > 0 ? source.getNotes() : fallbackNotes);
        destination.setCombo(source.getCombo());
        destination.setMinbp(source.getMinbp());
        destination.setOption(source.getOption());
    }

    public abstract String getName(GameContext main);
    public abstract ScoreData getTarget(GameContext main);    

    public ScoreData getCourseTarget(GameContext main, ScoreData previousBest) {
        return courseScore(main, "NO DATA", 0);
    }

    protected static boolean isStandardCourse(GameContext main) {
        var score = main.getPlayerResource().getCourseScoreData();
        return score == null || score.getRule() != BMSPlayerRule.LunaticRave2;
    }

    protected static int courseNotes(GameContext main) {
        var resource = main.getPlayerResource();
        if (resource.getCourseScoreData() != null) return resource.getCourseScoreData().getNotes();
        var models = resource.getCourseBMSModels();
        return models != null ? Arrays.stream(models).mapToInt(model -> model.getTotalNotes()).sum() : 0;
    }

    protected static ScoreData courseScore(GameContext main, String name, int points) {
        var score = new ScoreData();
        score.setNotes(courseNotes(main));
        score.setPlayer(name);
        score.setEpg(points / 2);
        score.setEgr(points % 2);
        return score;
    }
}

/**
 * ターゲット:固定レート
 *
 * @author exch
 */
class StaticTargetProperty extends TargetProperty {

	/**
	 * スコアレート(0%-100%)
	 */
    private float rate;
    
    private String name;

    public StaticTargetProperty(String id, String name, float rate) {
    	super(id);
    	this.name = name;
        this.rate = rate;
    }

	@Override
	public String getName(GameContext main) {
		return name;
	}

    @Override
    public ScoreData getTarget(GameContext main) {
        resetTarget();
        int rivalscore = (int)Math.ceil(maximum(main) * rate / 100f);
		targetScore.setPlayer(getName(main));
		assignTarget(rivalscore, main);
        return targetScore;
    }

    @Override
    public ScoreData getCourseTarget(GameContext main, ScoreData previousBest) {
        return courseScore(main, getName(main), (int) Math.ceil(courseNotes(main) * 2 * rate / 100f));
    }
    
    public static TargetProperty getTargetProperty(String id) {
		switch(id) {
			case "RATE_A-":
				return new StaticTargetProperty("RATE_A-", "RANK A-",   100.0f * 17.0f / 27.0f);
			case "RATE_A":
				return new StaticTargetProperty("RATE_A", "RANK A",   100.0f * 18.0f / 27.0f);
			case "RATE_A+":
				return new StaticTargetProperty("RATE_A+", "RANK A+",   100.0f * 19.0f / 27.0f);
			case "RATE_AA-":
				return new StaticTargetProperty("RATE_AA-", "RANK AA-",   100.0f * 20.0f / 27.0f);
			case "RATE_AA":
				return new StaticTargetProperty("RATE_AA", "RANK AA",   100.0f * 21.0f / 27.0f);
			case "RATE_AA+":
				return new StaticTargetProperty("RATE_AA+", "RANK AA+",   100.0f * 22.0f / 27.0f);
			case "RATE_AAA-":
				return new StaticTargetProperty("RATE_AAA-", "RANK AAA-",   100.0f * 23.0f / 27.0f);
			case "RATE_AAA":
				return new StaticTargetProperty("RATE_AAA", "RANK AAA",   100.0f * 24.0f / 27.0f);
			case "RATE_AAA+":
				return new StaticTargetProperty("RATE_AAA+", "RANK AAA+",   100.0f * 25.0f / 27.0f);
			case "RATE_MAX-":
				return new StaticTargetProperty("RATE_MAX-", "RANK MAX-",   100.0f * 26.0f / 27.0f);
			case "MAX":
				return new StaticTargetProperty(id, "MAX", 100.0f);
		}

		if(id.startsWith("RATE_")) {
			try {
				float index = Float.parseFloat(id.substring(5));
				if(index >= 0f && index <= 100f) {
					return new StaticTargetProperty("RATE_" + index, "SCORE RATE " + index + "%",   index);
				}
			} catch (NumberFormatException e) {

			}
		}
		return null;
	}
}

/**
 * ターゲット:ライバル
 *
 * @author exch
 */
class RivalTargetProperty extends TargetProperty {

	static final String KEY_PREFIX = "RIVAL_ID_";

	private final Target target;
   
    private final int index;
    /** ライバルの識別子。番号で指す場合は null / The rival named by the target; null if it is named by number. */
    private final String rivalKey;

    public RivalTargetProperty(Target target, int index) {
    	super("RIVAL_" + (index + 1));
    	this.target = target;
        this.index = index;
        rivalKey = null;
    }

    private RivalTargetProperty(String rivalKey) {
        super(rivalTargetId(rivalKey));
        target = Target.INDEX;
        index = -1;
        this.rivalKey = rivalKey;
    }

    int legacyIndex() {
        return target == Target.INDEX ? index : -1;
    }

    private RivalData selectedRival(RivalDataAccessor accessor) {
        if (rivalKey != null) return accessor.findRival(rivalKey);
        var rivals = accessor.getRivals();
        return index >= 0 && index < rivals.size() ? rivals.get(index) : null;
    }

	@Override
	public String getName(GameContext main) {
    	switch(target) {
    	case INDEX:
    		final RivalData rival = selectedRival(main.getRivalDataAccessor());
    		return rival != null ? "RIVAL " + rival.information().getName() : "NO RIVAL";
    	case RANK:
    		return index > 0 ? "RIVAL RANK " + (index + 1) : "RIVAL TOP";
    	case NEXT:
    		return "RIVAL NEXT " + (index + 1);
    	}
		return "NO RIVAL";
	}

    @Override
    public ScoreData getTarget(GameContext main) {
        if (!main.getPlayerResource().getPrimaryScoringSelection().isStandard()) return null;
        resetTarget();
    	String name = null;
    	ScoreData score = null;
    	ScoreData[] scores = null;
    	switch(target) {
    	case INDEX:
    		final RivalData rival = selectedRival(main.getRivalDataAccessor());
    		if(rival != null) {
    			name = rival.information().getName();
    			score = rival.scores().readScoreData(main.getPlayerResource().getSongdata(), main.getPlayerConfig().getLnmode());
    		}
        	break;
    	case RANK:
    		scores = createScoreArray(main);
    		if(scores.length > 0) {
        		Arrays.sort(scores, (s1, s2) -> (s2.getExscore() - s1.getExscore()));
        		score = scores[index < scores.length ? index : scores.length - 1];
        		name = score.getPlayer();
    		}
    		
    		break;
    	case NEXT:
    		scores = createScoreArray(main);
    		if(scores.length > 0) {
        		Arrays.sort(scores, (s1, s2) -> (s2.getExscore() - s1.getExscore()));
        		
        		int rank = Math.max(scores.length -1 - index , 0);
    			for(int i = 0;i  < scores.length; i++) {
    				if(scores[i].getPlayer().length() == 0) {
    					rank = Math.max(i - index , 0);
    				}
    			}
        		score = scores[rank];
        		name = score.getPlayer();
    		}
    		break;
    		
    	}
    	
    	if(score != null) {
    		targetScore.setPlayer(name);
            copyTargetJudgments(score, songNotes(main));
    	} else if(name != null) {
    		targetScore.setPlayer("NO DATA");
    		targetScore.setOption(0);
    	} else {
    		targetScore.setPlayer("NO RIVAL");
    		targetScore.setOption(0);
    	}
    	
        return targetScore;
    }
    
    private ScoreData[] createScoreArray(GameContext main) {
		Array<ScoreData> scorearray = new Array<ScoreData>();
		for(RivalData rival : main.getRivalDataAccessor().getRivals()) {
			ScoreData sd = rival.scores().readScoreData(main.getPlayerResource().getSongdata(), main.getPlayerConfig().getLnmode());
			if(sd != null) {
				sd.setPlayer(rival.information().getName());
				scorearray.add(sd);
			}
		}
		
		ScoreData myscore = main.getPlayDataAccessor().readScoreData(main.getPlayerResource().getSongdata().getBMSModel(), main.getPlayerConfig().getLnmode());
		if(myscore != null) {
			myscore.setPlayer("");
			scorearray.add(myscore);
		}
		return scorearray.toArray(ScoreData.class);
    }

    @Override
    public ScoreData getCourseTarget(GameContext main, ScoreData previousBest) {
        var rivals = main.getRivalDataAccessor();
        if (rivals == null) return courseScore(main, "NO RIVAL", 0);
        if (target == Target.INDEX) {
            var score = aggregateCourseRival(main, selectedRival(rivals));
            return score != null ? score : courseScore(main, "NO DATA", 0);
        }
        var scores = new Array<ScoreData>();
        for (var rival : rivals.getRivals()) {
            var score = aggregateCourseRival(main, rival);
            if (score != null) scores.add(score);
        }
        if (previousBest != null) scores.add(previousBest);
        var sorted = scores.toArray(ScoreData.class);
        Arrays.sort(sorted, (a, b) -> Integer.compare(b.getExscore(), a.getExscore()));
        if (sorted.length == 0) return courseScore(main, "NO DATA", 0);
        int rank = Math.min(index, sorted.length - 1);
        if (target == Target.NEXT) {
            rank = Math.max(sorted.length - 1 - index, 0);
            for (int i = 0; i < sorted.length; i++) {
                if (sorted[i] == previousBest) rank = Math.max(i - index, 0);
            }
        }
        if (sorted[rank] != previousBest) return sorted[rank];
        var result = courseScore(main, "", 0);
        copyJudgments(result, previousBest, courseNotes(main));
        return result;
    }

    private ScoreData aggregateCourseRival(GameContext main, RivalData rival) {
        var course = main.getPlayerResource().getCourseData();
        // ライバルのコーススコアは beatoraja の判定方式なので、ほかの方式とは比べない
        if (course == null || rival == null || !isStandardCourse(main)) return null;
        var cache = rival.scores();
        var info = rival.information();
        var total = courseScore(main, info.getName(), 0);
        boolean first = true;
        for (var song : course.getSong()) {
            var score = cache.readScoreData(song, main.getPlayerConfig().getLnmode());
            if (score == null) return null;
            for (int judge = 0; judge < 6; judge++) {
                total.addJudgeCount(judge, true, score.getJudgeCount(judge, true));
                total.addJudgeCount(judge, false, score.getJudgeCount(judge, false));
            }
            total.setOption(first ? score.getOption() : total.getOption() == score.getOption() ? total.getOption() : -1);
            first = false;
        }
        return total;
    }
    
    public static TargetProperty getTargetProperty(String id) {
    	if(id.startsWith(KEY_PREFIX)) {
    		return new RivalTargetProperty(id.substring(KEY_PREFIX.length()));
    	} else if(id.startsWith("RIVAL_NEXT_")) {
    		try {
        		int index = Integer.parseInt(id.substring(11));
        		if(index > 0) {
        			return new RivalTargetProperty(Target.NEXT, index - 1);
        		}
    		} catch (NumberFormatException e) {
    			
    		}
    	} else if(id.startsWith("RIVAL_RANK_")) {
    		try {
        		int index = Integer.parseInt(id.substring(11));
        		if(index > 0) {
        			return new RivalTargetProperty(Target.RANK, index - 1);
        		}
    		} catch (NumberFormatException e) {
    			
    		}
    	} else if(id.startsWith("RIVAL_")) {
    		try {
        		int index = Integer.parseInt(id.substring(6));
        		if(index > 0) {
        			return new RivalTargetProperty(Target.INDEX, index - 1);
        		}
    		} catch (NumberFormatException e) {
    			
    		}
    	}
    	return null;
    }
    
    enum Target {
    	INDEX, NEXT, RANK
    }
}

class NextRankTargetProperty extends TargetProperty {

    public NextRankTargetProperty() {
        super("RANK_NEXT");
    }

	@Override
	public String getName(GameContext main) {
		return "NEXT RANK";
	}

    @Override
    public ScoreData getTarget(GameContext main) {
        resetTarget();
        var resource = main.getPlayerResource();
        var model = resource.getBMSModel();
        ScoreData now = resource.getPrimaryScoringSelection().isStandard()
                ? main.getPlayDataAccessor().readScoreData(model, main.getPlayerConfig().getLnmode())
                : main.getPlayDataAccessor().readRuleBest(resource.getPrimaryScoringSelection().effective(), model.getSHA256(),
                        model.containsUndefinedLongNote() ? model.getLntype() : 0);
        final int nowscore = now != null ? now.getRuleScore() : 0;
        final int max = maximum(main);
        int targetscore = max;
        for(int i = 15;i < 27;i++) {
            int target = (int)Math.ceil(max * i / 27f);
            if(nowscore < target) {
            	targetscore = target;
            	break;
            }
        }
		targetScore.setPlayer(getName(main));
		assignTarget(targetscore, main);
        return targetScore;

    }

    @Override
    public ScoreData getCourseTarget(GameContext main, ScoreData previousBest) {
        int maximum = courseNotes(main) * 2;
        int best = previousBest != null ? previousBest.getExscore() : 0;
        for (int rank = 15; rank < 27; rank++) {
            int points = (int) Math.ceil(maximum * rank / 27f);
            if (best < points) return courseScore(main, getName(main), points);
        }
        return courseScore(main, getName(main), maximum);
    }
}

/**
 * ターゲット:IR
 *
 * @author exch
 */
class InternetRankingTargetProperty extends TargetProperty {

    private final Target target;
    
    private final int value;
    
    private InternetRankingTargetProperty(Target target, int value) {
    	super("IR_" + target.name() + "_" + value);
        this.target = target;
        this.value = value;
    }

	@Override
	public String getName(GameContext main) {
    	switch(target) {
    	case NEXT:
    		return "IR NEXT " + value + "RANK";
    	case RANK:
    		return "IR RANK " + value;
    	case RANKRATE:
    		return "IR RANK TOP " + value + "%";
    	}
    	return "";
	}

    private volatile long requestVersion;

    @Override
    public ScoreData getTarget(GameContext main) {
        final long version = ++requestVersion;
        resetTarget();
        final var resource = main.getPlayerResource();
        if (!resource.getPrimaryScoringSelection().isStandard()) return null;
        final var ranking = resource.getRankingData();
        final var model = resource.getBMSModel();
        final var song = resource.getSongdata();
        final int notes = songNotes(main);
        if (ranking == null) return targetScore;
        final var previous = main.getPlayDataAccessor().readScoreData(model, main.getPlayerConfig().getLnmode());
        final int best = previous != null ? previous.getExscore() : 0;
        if (ranking.getState() == RankingData.FINISH) {
            applyRanking(ranking, best, notes);
            return targetScore;
        }
        final var owner = main.getCurrentState();
        if (owner == null || song == null) return targetScore;
        final var request = new PendingTarget(main, resource, model, resource.getReplayData(), targetScore);
        final var application = Gdx.app;
        Thread irprocess = new Thread(() -> {
            ranking.load(main.getIRStatus(), main.getRivalDataAccessor(), main.getPlayerConfig().getLnmode(), song, previous);
            while (ranking.getState() == RankingData.NONE || ranking.getState() == RankingData.ACCESS) {
                if (resource.getBMSModel() != request.model() || resource.getReplayData() != request.replay()) return;
                try { Thread.sleep(500); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            }
            if (ranking.getState() != RankingData.FINISH) return;
            Runnable complete = () -> {
                // Validate again on the application thread: another chart, replay or target may now be active.
                if (version != requestVersion || !request.active() || resource.getSongdata() != song
                        || resource.getRankingData() != ranking) return;
                var current = main.getCurrentState();
                if (!(current instanceof BMSPlayer || current instanceof MusicResult)) return;
                applyRanking(ranking, best, notes);
                var properties = current instanceof MusicResult result ? result.getPrimaryScoreDataProperty()
                        : current.getScoreDataProperty();
                properties.updateTargetScore(targetScore.getExscore());
            };
            if (application != null) application.postRunnable(complete);
            else complete.run();
        }, "IR target score");
        irprocess.setDaemon(true);
        irprocess.start();
        return targetScore;
    }

    private void applyRanking(RankingData ranking, int best, int notes) {
        resetTarget();
        if (ranking.getTotalPlayer() == 0) return;
        var score = ranking.getScore(getTargetRank(best, ranking));
        if (score == null) return;
        copyIRJudgments(targetScore, score, notes);
        targetScore.setPlayer(score.player != null && !score.player.isEmpty() ? score.player : "YOU");
    }

    private static void copyIRJudgments(ScoreData target, IRScoreData score, int fallbackNotes) {
        target.setEpg(score.epg); target.setLpg(score.lpg);
        target.setEgr(score.egr); target.setLgr(score.lgr);
        target.setEgd(score.egd); target.setLgd(score.lgd);
        target.setEbd(score.ebd); target.setLbd(score.lbd);
        target.setEpr(score.epr); target.setLpr(score.lpr);
        target.setEms(score.ems); target.setLms(score.lms);
        target.setNotes(score.notes > 0 ? score.notes : fallbackNotes);
        target.setCombo(score.maxcombo);
        target.setMinbp(score.minbp);
        target.setOption(score.option);
    }

    @Override
    public ScoreData getCourseTarget(GameContext main, ScoreData previousBest) {
        var cache = main.getRankingDataCache();
        var course = main.getPlayerResource().getCourseData();
        var ranking = cache != null && course != null && isStandardCourse(main) ? cache.get(course, main.getPlayerConfig().getLnmode()) : null;
        if (ranking == null || ranking.getState() != RankingData.FINISH || ranking.getTotalPlayer() == 0) {
            return courseScore(main, "NO DATA", 0);
        }
        var score = ranking.getScore(getTargetRank(previousBest != null ? previousBest.getExscore() : 0, ranking));
        var result = courseScore(main, score.player == null || score.player.isEmpty() ? "YOU" : score.player, score.getExscore());
        copyIRJudgments(result, score, courseNotes(main));
        return result;
    }

    int getTargetRank(int nowscore, RankingData ranking) {
        return switch (target) {
            case NEXT -> {
                // 全員より低いときは最下位の下にいるとみなし、そこから value 人上を狙う(ライバルの NEXT と同じ)。
                // Below everyone counts as one place under the last, as rival NEXT does: not the top player.
                int rank = Math.max(ranking.getTotalPlayer() - value, 0);
                for (int i = 0; i < ranking.getTotalPlayer(); i++) {
                    if (ranking.getScore(i).getExscore() <= nowscore) { rank = Math.max(i - value, 0); break; }
                }
                yield rank;
            }
            case RANK -> Math.min(ranking.getTotalPlayer(), value) - 1;
            case RANKRATE -> ranking.getTotalPlayer() * value / 100;
        };
    }

    public static TargetProperty getTargetProperty(String id) {
    	if(id.startsWith("IR_NEXT_")) {
    		try {
        		int index = Integer.parseInt(id.substring(8));
        		if(index > 0) {
        			return new InternetRankingTargetProperty(Target.NEXT, index);
        		}
    		} catch (NumberFormatException e) {
    			
    		}
    	}
    	if(id.startsWith("IR_RANK_")) {
    		try {
        		int index = Integer.parseInt(id.substring(8));
        		if(index > 0) {
        			return new InternetRankingTargetProperty(Target.RANK, index);
        		}
    		} catch (NumberFormatException e) {
    			
    		}
    	}
    	if(id.startsWith("IR_RANKRATE_")) {
    		try {
        		int index = Integer.parseInt(id.substring(12));
        		if(index > 0 && index < 100) {
        			return new InternetRankingTargetProperty(Target.RANKRATE, index);
        		}
    		} catch (NumberFormatException e) {
    			
    		}
    	}
    	return null;
    }
    
    enum Target {
    	NEXT, RANK, RANKRATE
    }

}

