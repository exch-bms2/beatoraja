package bms.player.beatoraja.play.judge;

import java.util.stream.IntStream;

/**
 * 判定の設定値
 *
 * @author exch
 */
public enum JudgeProperty {

    FIVEKEYS(new long[]{ -20000, 20000, -50000, 50000, -100000, 100000, -150000, 150000, -150000, 500000 },
            new long[]{ -30000, 30000, -60000, 60000, -110000, 110000, -160000, 160000, -160000, 500000},
            new long[]{ -120000, 120000, -150000, 150000, -200000, 200000, -250000, 250000},
            0,
            new long[]{ -130000, 130000, -160000, 160000, -110000, 110000, -260000, 260000},
            0,
            new boolean[]{true, true, true, false, false, false },
            MissCondition.ALWAYS,
            new boolean[]{true, true, true, true, true, false },
            JudgeWindowRule.NORMAL
            ),
    SEVENKEYS(new long[]{ -20000, 20000, -60000, 60000, -150000, 150000, -280000, 220000, -150000, 500000 },
            new long[]{ -30000, 30000, -70000, 70000, -160000, 160000, -290000, 230000, -160000, 500000},
            new long[]{ -120000, 120000, -160000, 160000, -200000, 200000, -280000, 220000},
            0,
            new long[]{ -130000, 130000, -170000, 170000, -210000, 210000, -290000, 230000},
            0,
            new boolean[]{true, true, true, false, false, true },
            MissCondition.ALWAYS,
            new boolean[]{true, true, true, true, true, false },
            JudgeWindowRule.NORMAL
            ),
    PMS(new long[]{ -20000, 20000, -50000, 50000, -117000, 117000, -183000, 183000, -175000, 500000 },
            new long[]{},
            new long[]{ -120000, 120000, -150000, 150000, -217000, 217000, -283000, 283000},
            200000,
            new long[]{},
            0,
            new boolean[]{true, true, true, false, false, false },
            MissCondition.ONE,
            new boolean[]{true, true, true, false, true, false },
            JudgeWindowRule.PMS
            ),
	KEYBOARD(new long[]{ -30000, 30000, -90000, 90000, -200000, 200000, -320000, 240000, -200000, 650000 },
			new long[]{},
			new long[]{ -160000, 25000, -200000, 75000, -260000, 140000, -320000, 240000},
            0,
			new long[]{},
            0,
            new boolean[]{true, true, true, false, false, true },
            MissCondition.ALWAYS,
            new boolean[]{true, true, true, true, true, false },
            JudgeWindowRule.NORMAL
			),
    /** raindrop's default BMS/BMSON timing windows at a 100% judge rank. */
    RAINDROP(new long[]{ -22000, 22000, -55000, 55000, -137500, 137500, -250000, 250000, -250000, 625000 },
            new long[]{ -22000, 22000, -55000, 55000, -137500, 137500, -250000, 250000, -250000, 625000 },
            new long[]{ -22000, 22000, -55000, 55000, -137500, 137500, -250000, 250000, -250000, 625000 },
            0,
            new long[]{ -22000, 22000, -55000, 55000, -137500, 137500, -250000, 250000, -250000, 625000 },
            0,
            new boolean[]{true, true, true, false, false, false },
            MissCondition.ALWAYS,
            new boolean[]{true, true, true, true, true, false },
            JudgeWindowRule.NORMAL
            ),
    /** Pulsus's default LR2 NORMAL-compatible timing windows. */
    PULSUS(new long[]{ -18000, 18000, -40000, 40000, -100000, 100000, -200000, 200000, -200000, 1000000 },
            new long[]{ -18000, 18000, -40000, 40000, -100000, 100000, -200000, 200000, -200000, 1000000 },
            new long[]{ -18000, 18000, -40000, 40000, -100000, 100000, -200000, 200000, -200000, 1000000 },
            0,
            new long[]{ -18000, 18000, -40000, 40000, -100000, 100000, -200000, 200000, -200000, 1000000 },
            0,
            new boolean[]{true, true, true, false, false, false },
            MissCondition.ALWAYS,
            new boolean[]{true, true, true, true, true, false },
            JudgeWindowRule.NORMAL
            ),
    /** Bemuse's normal timegates for level 6 and above. */
    BEMUSE(new long[]{ -20000, 20000, -50000, 50000, -100000, 100000, -200000, 200000 },
            new long[]{ -20000, 20000, -50000, 50000, -100000, 100000, -200000, 200000 },
            new long[]{ -40000, 40000, -100000, 100000, -200000, 200000, -200000, 200000 },
            0,
            new long[]{ -40000, 40000, -100000, 100000, -200000, 200000, -200000, 200000 },
            0,
            new boolean[]{true, true, true, false, false, false },
            MissCondition.ALWAYS,
            new boolean[]{true, true, true, true, true, false },
            JudgeWindowRule.NORMAL
            ),
	;

    /**
     * 通常ノートの格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
     */
    private final long[] note;
    /**
     * スクラッチノートの格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
     */
    private final long[] scratch;
    /**
     * 通常ロングノート終端の格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
     */
    private final long[] longnote;
    
    public final long longnoteMargin;
    /**
     * スクラッチロングノート終端の格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
     */
    private final long[] longscratch;
    
    public final long longscratchMargin;

    /**
     * 各判定毎のコンボ継続
     */
    public final boolean[] combo;
    /**
     * MISSの発生回数
     */
    public final MissCondition miss;
    /**
     * 各判定毎のノートの判定を消失するかどうか。PG, GR, GD, BD, PR, MSの順
     */
    public final boolean[] judgeVanish;
    
    public final JudgeWindowRule windowrule;

    private JudgeProperty(long[] note, long[] scratch, long[] longnote, long longnoteMargin, long[] longscratch, long longscratchMargin, boolean[] combo, MissCondition miss, boolean[] judgeVanish, JudgeWindowRule windowrule) {
        this.note = note;
        this.scratch = scratch;
        this.longnote = longnote;
        this.longnoteMargin = longnoteMargin;
        this.longscratch = longscratch;
        this.longscratchMargin = longscratchMargin;
        this.combo = combo;
        this.miss = miss;
        this.judgeVanish = judgeVanish;
        this.windowrule = windowrule;
    }

    public int[] getNoteJudge(int judgerank, int[] judgeWindowRate) {
    	return convertMilli(windowrule.create(note, judgerank, judgeWindowRate));
    }

    public int[] getLongNoteEndJudge(int judgerank, int[] judgeWindowRate) {
    	return convertMilli(windowrule.create(longnote, judgerank, judgeWindowRate));
    }

    public int[] getScratchJudge(int judgerank, int[] judgeWindowRate) {
    	return convertMilli(windowrule.create(scratch, judgerank, judgeWindowRate));
    }

    public int[] getLongScratchEndJudge(int judgerank, int[] judgeWindowRate) {
    	return convertMilli(windowrule.create(longscratch, judgerank, judgeWindowRate));
    }
    
    private int[] convertMilli(long[] judge) {
    	int[] mjudge = new int[judge.length];
    	for(int i = 0;i < mjudge.length;i++) {
			mjudge[i] = (int) (judge[i] / 1000);
    	}
    	return mjudge;
    }

	public long[] getJudgeWindow(NoteType notetype, int judgerank, int[] judgeWindowRate) {
		return getJudgeWindow(notetype, windowrule.getJudgeRank(judgerank), judgeWindowRate);
	}

	public long[] getJudgeWindow(NoteType notetype, int[] judgerank, int[] judgeWindowRate) {
    	return switch(notetype) {
			case NOTE -> windowrule.create(note, judgerank, judgeWindowRate);
			case LONGNOTE_END -> windowrule.create(longnote, judgerank, judgeWindowRate);
			case SCRATCH -> windowrule.create(scratch, judgerank, judgeWindowRate);
			case LONGSCRATCH_END -> windowrule.create(longscratch, judgerank, judgeWindowRate);
			default -> windowrule.create(note, judgerank, judgeWindowRate);
    	};
    }
    
    public static class JudgeWindow {
    	
        /**
         * 通常ノートの格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
         */
        private final long[] note;
        /**
         * スクラッチノートの格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
         */
        private final long[] scratch;
        /**
         * 通常ロングノート終端の格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
         */
        private final long[] longnote;
        /**
         * スクラッチロングノート終端の格判定幅。PG, GR, GD, BD, MSの順で{LATE下限, EARLY上限}のセットで表現する。
         */
        private final long[] longscratch;

		public JudgeWindow(JudgeProperty property, int judgerank, int[] judgeWindowRate) {
			this(property, property.windowrule.getJudgeRank(judgerank), judgeWindowRate);
		}

        public JudgeWindow(JudgeProperty property, int[] judgerank, int[] judgeWindowRate) {
        	note = property.windowrule.create(property.note, judgerank, judgeWindowRate);
        	scratch = property.windowrule.create(property.scratch, judgerank, judgeWindowRate);
        	longnote = property.windowrule.create(property.longnote, judgerank, judgeWindowRate);
        	longscratch = property.windowrule.create(property.longscratch, judgerank, judgeWindowRate);
        }

        public final long getTime(NoteType type, int judge, boolean early) {
        	final long[] judges = getJudgeWindow(type);
        	final int index = judge * 2 + (early ? 1 : 0);
        	if(index >= 0 && index < judges.length) {
        		return judges[index];
        	}
        	return 0;
        }        

        public final int getJudge(NoteType type, long difftime) {
        	int judge = 0;
        	final long[] mjudge = getJudgeWindow(type);
        	for (; judge < mjudge.length / 2 && !(difftime >= mjudge[judge * 2] && difftime <= mjudge[judge * 2 + 1]); judge++);
        	return judge;
        }

        final boolean hasWindow(NoteType type, int judge) {
            return judge * 2 < getJudgeWindow(type).length;
        }
        
        private final long[] getJudgeWindow(NoteType type) {
        	return switch(type) {
	        	case NOTE -> note;
	        	case LONGNOTE_END -> longnote;
	        	case SCRATCH -> scratch;
	        	case LONGSCRATCH_END -> longscratch;
        	};
        }
    }
    
    public enum MissCondition {
    	ONE, ALWAYS
    }
    
    public enum NoteType {
    	NOTE, LONGNOTE_END, SCRATCH, LONGSCRATCH_END
    }
    
    public enum JudgeWindowRule {
    	NORMAL (new int[][]{{25,25,25,25,100}, {50,50,50,50,100}, {75,75,75,75,100}, {100,100,100,100,100}, {125,125,125,125,100}}, new boolean[]{false, false, false, false, true}),
    	PMS (new int[][]{{100,33,33,100,100}, {100,50,50,100,100}, {100,70,70,100,100}, {100,100,100,100,100}, {100,133,133,100,100}}, new boolean[]{true, false, false, true, true});
    	
    	/**
    	 * JUDGERANKの倍率(VERYHARD, HARD, NORMAL, EASY, VERYEASY)
    	 */
    	public final int[][] judgerank;
        /**
         * 各判定幅をjudgerankによらず固定にするかどうか(PG, GR, GD, BD, MSの順)
         */
    	public final boolean[] fixjudge;

		public int[] getJudgeRank(int judgerank) {
			return IntStream.range(0, fixjudge.length).map(i -> fixjudge[i] ? 100 : judgerank).toArray();
		}

		public long[] create(long[] org, int judgerank, int[] judgeWindowRate) {
			return create(org, getJudgeRank(judgerank), judgeWindowRate);
		}

		public long[] create(long[] org, int[] judgerank, int[] judgeWindowRate) {
    		final long[] judge = new long[org.length];
    		for (int i = 0; i < judge.length / 2; i++) {
    			for(int j = 0;j < 2;j++) {
					judge[i * 2 + j] = fixjudge[i] ? org[i * 2 + j] : org[i * 2 + j] * judgerank[i] / 100;
    			}
    		}

    		int fixmin = -1;
    		for (int i = 0; i < Math.min(org.length, 4); i++) {
    			if(fixjudge[i]) {
    				fixmin = i;
    				continue;
    			}
        		int fixmax = -1;
    			for(int j = i + 1;j < 4;j++) {
        			if(fixjudge[j]) {
        				fixmax = j;
        				break;
        			}
    			}
        		
    			for(int j = 0;j < 2;j++) {
					if(fixmin != -1 && Math.abs(judge[i * 2 + j]) < Math.abs(judge[fixmin * 2 + j])) {
						judge[i * 2 + j] = judge[fixmin * 2 + j];
					}
					if(fixmax != -1 && Math.abs(judge[i * 2 + j]) > Math.abs(judge[fixmax * 2 + j])) {
						judge[i * 2 + j] = judge[fixmax * 2 + j];
					}
    			}
    		}

    		// judgeWindowRateによる補正
    		for (int i = 0; i < Math.min(org.length, 3); i++) {
    			for(int j = 0;j < 2;j++) {
					judge[i * 2 + j] = judge[i * 2 + j]*judgeWindowRate[i] / 100;
					if(Math.abs(judge[i * 2 + j]) > Math.abs(judge[6 + j])) {
						judge[i * 2 + j] = judge[6 + j];
					}
					if(i > 0 && Math.abs(judge[i * 2 + j]) < Math.abs(judge[i * 2 - 2 + j])) {
						judge[i * 2 + j] = judge[i * 2 - 2 + j];
					}
    			}
    		}
    		
    		return judge;
        }
        
        private JudgeWindowRule(int[][] judgerank, boolean[] fixjudge) {
        	this.judgerank = judgerank;
        	this.fixjudge = fixjudge;
        }
    }
}
