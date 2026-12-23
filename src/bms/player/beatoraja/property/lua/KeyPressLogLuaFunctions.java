package bms.player.beatoraja.property.lua;

import bms.player.beatoraja.skin.lua.TimerUtility;
import bms.player.beatoraja.skin.lua.ProbeableInteger;
import bms.player.beatoraja.skin.lua.ProbeableFloat;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.keylog.KeyPressLog;
import bms.player.beatoraja.play.keylog.KeyPressStats;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.ThreeArgFunction;
import org.luaj.vm2.lib.TwoArgFunction;

/**
 * 打鍵ログを読む main_state の関数。タイマーIDを使わず、値を Java の関数としてスキンに渡す。
 * 返す関数は描画中に Lua を通らずに読まれる(タイマーは {@link TimerUtility.ProbeableTimer}、
 * 整数は {@link ProbeableInteger}、小数は {@link ProbeableFloat})。
 *
 * <pre>
 * -- スロット毎 / per slot
 * main_state.key_log_timer(side, offset, slot)          -- 押した時刻のタイマー / press timer
 * main_state.key_log_release_timer(side, offset, slot)  -- 離した時刻のタイマー / release timer
 * main_state.key_log_judge(side, offset, slot)          -- 判定値 (整数) / judgement value (integer)
 * main_state.key_log_slots                              -- スロット数 (16) / number of slots
 * -- 集計 / totals
 * main_state.key_log_count(side, offset, kinds)         -- 回数 (整数) / count (integer)
 * main_state.key_log_rate{side=, offset=, kinds=, of=, scale=}  -- 比率 0..1 (小数) / ratio 0..1 (float)
 * main_state.key_log_hits(window_ms [, update_ms])      -- 直近の全レーン押下数 (整数) / recent presses on all lanes (integer)
 * main_state.key_log_interval(side, offset)             -- 直前の押下間隔 ms (整数) / last press interval in ms (integer)
 * main_state.key_log_chatter_timer(side, offset, threshold_ms)  -- チャタリング警告のタイマー / chattering alert timer
 * -- 保存される打鍵数 / saved key presses
 * main_state.key_log_total(side, offset [, "today"])    -- 累計(または今日の分)に、このプレイの押下を足した数 (整数) /
 *                                                        -- all-time (or today's) presses plus this play's (integer)
 * </pre>
 * key_log_total は手で入力したプレイ(PLAY/PRACTICE)の押下だけを数え、プレイの終わりにスコアデータベースへ保存する。
 * 今日の区切りはローカル時刻の0時(プレイヤーの統計と同じ)。オートプレイやリプレイ中は保存済みの値だけを返す。
 * key_log_total counts only presses from plays input by hand (PLAY/PRACTICE) and saves them to the score database
 * when the play ends. "Today" starts at local midnight, as the player statistics do. During autoplay or a replay it
 * returns the saved count alone.
 * <ul>
 * <li>side: レーンの 1P/2P 側 (0, 1)。KEYON タイマーと同じ / lane side (0, 1), as the KEYON timers use it</li>
 * <li>offset: スキンオフセット (0: 皿, 1-9: 鍵盤, 10-99)。KEYON タイマーと同じ / skin offset, as the KEYON timers use it</li>
 * <li>slot: 1 から key_log_slots。押下は通し番号順に 1, 2, ... と入り、一周すると古いものから上書きする /
 *     1 to key_log_slots; presses fill 1, 2, ... in order and overwrite the oldest after a full turn</li>
 * <li>kinds: 種類名、またはその配列(合計になる)。"press" "empty" "pg" "gr" "gd" "bd" "pr" "ms" "fast" "slow"。
 *     fast/slow は PG を除く / a kind name, or an array of them (summed). fast/slow leave out PG</li>
 * </ul>
 * 判定値: 0 = 判定なし(空打ち、LN始点)、1 = PGREAT、以降は 判定×2 + (FASTなら0、SLOWなら1)。
 * GREAT 2/3、GOOD 4/5、BAD 6/7、POOR 8/9、空POOR 10/11。0-7 と 10/11 は VALUE_JUDGE_* と同じ並び。
 * <p>
 * Judgement values: 0 = none (empty press, LN start), 1 = PGREAT, then judgement × 2 + (0 for FAST, 1 for SLOW):
 * GREAT 2/3, GOOD 4/5, BAD 6/7, POOR 8/9, empty POOR 10/11. 0-7 and 10/11 follow VALUE_JUDGE_*.
 * <p>
 * key_log_rate の scale: "lane" (既定) はそのレーンの of の合計、"max_lane" は同じ側で of の合計が最大のレーンを分母にする。
 * of の既定は "press"。分母が 0 なら 0 を返す。
 * key_log_rate scale: "lane" (default) divides by the lane's total of {@code of}; "max_lane" divides by the
 * largest total of {@code of} among the lanes on the same side. {@code of} defaults to "press"; a zero denominator gives 0.
 * <p>
 * スキンはプレイヤー登録より先に読み込まれるので、レーンは読み出しの時に引き、レーン構成が変わるまでキャッシュする。
 * 集計値は打鍵ログの変更番号が変わった時だけ計算し直す。
 * The skin loads before the players are registered, so each function looks its lane up when read and caches it
 * until the lane layout changes. Totals are recomputed only when the log's change number moves.
 */
final class KeyPressLogLuaFunctions {

	private static final String[] KIND_NAMES = {"press", "empty", "pg", "gr", "gd", "bd", "pr", "ms", "fast", "slow"};

	private KeyPressLogLuaFunctions() {
	}

	static void export(LuaTable table, MainState state) {
		table.set("key_log_slots", KeyPressLog.SLOTS);
		table.set("key_log_timer", new ThreeArgFunction() {
			@Override
			public LuaValue call(LuaValue side, LuaValue offset, LuaValue slot) {
				return new SlotTimer(new SlotRef(state, side.checkint(), offset.checkint(), slot.checkint()), false);
			}
		});
		table.set("key_log_release_timer", new ThreeArgFunction() {
			@Override
			public LuaValue call(LuaValue side, LuaValue offset, LuaValue slot) {
				return new SlotTimer(new SlotRef(state, side.checkint(), offset.checkint(), slot.checkint()), true);
			}
		});
		table.set("key_log_judge", new ThreeArgFunction() {
			@Override
			public LuaValue call(LuaValue side, LuaValue offset, LuaValue slot) {
				return new SlotJudge(new SlotRef(state, side.checkint(), offset.checkint(), slot.checkint()));
			}
		});
		table.set("key_log_count", new ThreeArgFunction() {
			@Override
			public LuaValue call(LuaValue side, LuaValue offset, LuaValue kinds) {
				return new LaneCount(new LaneRef(state, side.checkint(), offset.checkint()), parseKinds(kinds, "kinds"));
			}
		});
		table.set("key_log_rate", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue options) {
				final LuaTable t = options.checktable();
				final LuaValue scale = t.get("scale");
				final boolean maxLane;
				if (scale.isnil() || scale.tojstring().equals("lane")) {
					maxLane = false;
				} else if (scale.tojstring().equals("max_lane")) {
					maxLane = true;
				} else {
					throw new LuaError("key_log_rate: scale must be \"lane\" or \"max_lane\": " + scale.tojstring());
				}
				final LuaValue of = t.get("of");
				return new LaneRate(new LaneRef(state, t.get("side").optint(0), t.get("offset").checkint()),
						parseKinds(t.get("kinds"), "kinds"),
						of.isnil() ? new int[]{KeyPressLog.COUNT_PRESS} : parseKinds(of, "of"), maxLane);
			}
		});
		table.set("key_log_hits", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue windowMs, LuaValue updateMs) {
				return new Hits(state, windowMs.checklong() * 1000, updateMs.optlong(0) * 1000);
			}
		});
		table.set("key_log_interval", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue side, LuaValue offset) {
				return new LaneInterval(new LaneRef(state, side.checkint(), offset.checkint()));
			}
		});
		table.set("key_log_total", new ThreeArgFunction() {
			@Override
			public LuaValue call(LuaValue side, LuaValue offset, LuaValue scope) {
				final boolean today;
				if (scope.isnil() || scope.tojstring().equals("total")) {
					today = false;
				} else if (scope.tojstring().equals("today")) {
					today = true;
				} else {
					throw new LuaError("key_log_total: scope must be \"total\" or \"today\": " + scope.tojstring());
				}
				return new SavedTotal(state, side.checkint(), offset.checkint(), today);
			}
		});
		table.set("key_log_chatter_timer", new ThreeArgFunction() {
			@Override
			public LuaValue call(LuaValue side, LuaValue offset, LuaValue thresholdMs) {
				return new ChatterTimer(new LaneRef(state, side.checkint(), offset.checkint()), thresholdMs.checklong() * 1000);
			}
		});
	}

	/**
	 * 判定値に符号化する。 Encodes a judgement value.
	 *
	 * @param judgement 0:PG ... 5:空POOR、または {@link KeyPressLog#JUDGE_NONE}
	 * @param fastMicro 判定のずれ(us、正ならFAST) / timing offset (us, positive is FAST)
	 */
	static int encodeJudge(int judgement, long fastMicro) {
		if (judgement < 0) {
			return 0;
		}
		if (judgement == 0) {
			return 1;
		}
		return judgement * 2 + (fastMicro > 0 ? 0 : 1);
	}

	/** 種類名、またはその配列を集計の種類に変換する / Turns a kind name, or an array of them, into count kinds */
	static int[] parseKinds(LuaValue value, String name) {
		if (value.isstring()) {
			return new int[]{kind(value.tojstring())};
		}
		if (value.istable()) {
			final LuaTable t = value.checktable();
			final int n = t.length();
			if (n == 0) {
				throw new LuaError("key_log: " + name + " is empty");
			}
			final int[] kinds = new int[n];
			for (int i = 0; i < n; i++) {
				kinds[i] = kind(t.get(i + 1).checkjstring());
			}
			return kinds;
		}
		throw new LuaError("key_log: " + name + " must be a kind name or an array of kind names");
	}

	private static int kind(String name) {
		for (int i = 0; i < KIND_NAMES.length; i++) {
			if (KIND_NAMES[i].equals(name)) {
				return i;
			}
		}
		throw new LuaError("key_log: unknown kind \"" + name + "\"");
	}

	private static long sum(KeyPressLog log, int lane, int[] kinds) {
		long total = 0;
		for (int kind : kinds) {
			total += log.getCount(lane, kind);
		}
		return total;
	}

	/** 打鍵ログ。プレイ画面以外やプレイヤー登録前は null / The log, or null outside play or before the player is registered */
	private static KeyPressLog log(MainState state) {
		return state instanceof BMSPlayer player ? player.getKeyPressLog(0) : null;
	}

	/** (side, offset) が指すレーン / The lane that (side, offset) names */
	static class LaneRef {
		final MainState state;
		final int side;
		private final int offset;
		private KeyPressLog cachedLog;
		private int cachedVersion;
		private int cachedLane = -1;

		LaneRef(MainState state, int side, int offset) {
			this.state = state;
			this.side = side;
			this.offset = offset;
		}

		KeyPressLog log() {
			return KeyPressLogLuaFunctions.log(state);
		}

		/** レーン番号。無ければ -1 / The lane, or -1 */
		int lane(KeyPressLog log) {
			if (log != cachedLog || log.getLayoutVersion() != cachedVersion) {
				cachedLog = log;
				cachedVersion = log.getLayoutVersion();
				cachedLane = log.findLane(side, offset);
			}
			return cachedLane;
		}
	}

	/** (side, offset, slot) が指す打鍵ログのスロット / The key press log slot that (side, offset, slot) names */
	static final class SlotRef extends LaneRef {
		private final int slot;

		SlotRef(MainState state, int side, int offset, int slot) {
			super(state, side, offset);
			this.slot = slot >= 1 && slot <= KeyPressLog.SLOTS ? slot - 1 : -1;
		}

		@Override
		KeyPressLog log() {
			return slot >= 0 ? super.log() : null;
		}

		int slot() {
			return slot;
		}
	}

	private static final class SlotTimer extends TimerUtility.ProbeableTimer {
		private final SlotRef ref;
		private final boolean release;

		SlotTimer(SlotRef ref, boolean release) {
			this.ref = ref;
			this.release = release;
		}

		@Override
		protected long micro() {
			final KeyPressLog log = ref.log();
			if (log == null) {
				return Long.MIN_VALUE;
			}
			final int lane = ref.lane(log);
			return release ? log.getReleaseTime(lane, ref.slot()) : log.getPressTime(lane, ref.slot());
		}

		@Override
		protected boolean isDefinitelyOff() {
			return micro() == Long.MIN_VALUE;
		}

		@Override
		protected boolean isRepeatable() {
			return true;
		}
	}

	private static final class SlotJudge extends ProbeableInteger {
		private final SlotRef ref;

		SlotJudge(SlotRef ref) {
			this.ref = ref;
		}

		@Override
		protected int value() {
			final KeyPressLog log = ref.log();
			if (log == null) {
				return 0;
			}
			final int lane = ref.lane(log);
			return encodeJudge(log.getJudge(lane, ref.slot()), log.getFastMicro(lane, ref.slot()));
		}
	}

	private static final class LaneCount extends ProbeableInteger {
		private final LaneRef ref;
		private final int[] kinds;

		LaneCount(LaneRef ref, int[] kinds) {
			this.ref = ref;
			this.kinds = kinds;
		}

		@Override
		protected int value() {
			final KeyPressLog log = ref.log();
			if (log == null) {
				return 0;
			}
			return (int) Math.min(Integer.MAX_VALUE, sum(log, ref.lane(log), kinds));
		}
	}

	private static final class LaneRate extends ProbeableFloat {
		private final LaneRef ref;
		private final int[] kinds;
		private final int[] of;
		private final boolean maxLane;
		private KeyPressLog cachedLog;
		private long cachedChange = Long.MIN_VALUE;
		private int cachedVersion;
		private float cached;

		LaneRate(LaneRef ref, int[] kinds, int[] of, boolean maxLane) {
			this.ref = ref;
			this.kinds = kinds;
			this.of = of;
			this.maxLane = maxLane;
		}

		@Override
		protected float value() {
			final KeyPressLog log = ref.log();
			if (log == null) {
				cachedLog = null;
				return 0f;
			}
			if (log != cachedLog || log.getChangeCount() != cachedChange || log.getLayoutVersion() != cachedVersion) {
				cachedLog = log;
				cachedChange = log.getChangeCount();
				cachedVersion = log.getLayoutVersion();
				cached = compute(log);
			}
			return cached;
		}

		private float compute(KeyPressLog log) {
			final int lane = ref.lane(log);
			if (lane < 0) {
				return 0f;
			}
			long denominator;
			if (maxLane) {
				denominator = 0;
				for (int other = 0; other < log.getLaneCount(); other++) {
					if (log.getLanePlayer(other) == ref.side) {
						denominator = Math.max(denominator, sum(log, other, of));
					}
				}
			} else {
				denominator = sum(log, lane, of);
			}
			if (denominator <= 0) {
				return 0f;
			}
			return Math.max(0f, Math.min(1f, (float) sum(log, lane, kinds) / denominator));
		}
	}

	private static final class Hits extends ProbeableInteger {
		private final MainState state;
		private final long windowMicro;
		private final long updateMicro;
		private KeyPressLog cachedLog;
		private long lastUpdate = Long.MIN_VALUE;
		private int cached;

		Hits(MainState state, long windowMicro, long updateMicro) {
			this.state = state;
			this.windowMicro = windowMicro;
			this.updateMicro = updateMicro;
		}

		@Override
		protected int value() {
			final KeyPressLog log = log(state);
			if (log == null) {
				cachedLog = null;
				return 0;
			}
			final long now = state.timer.getNowMicroTime();
			if (log != cachedLog || updateMicro <= 0 || lastUpdate == Long.MIN_VALUE
					|| now < lastUpdate || now - lastUpdate >= updateMicro) {
				cachedLog = log;
				lastUpdate = now;
				cached = log.countPressesAfter(now - windowMicro);
			}
			return cached;
		}
	}

	private static final class LaneInterval extends ProbeableInteger {
		private final LaneRef ref;

		LaneInterval(LaneRef ref) {
			this.ref = ref;
		}

		@Override
		protected int value() {
			final KeyPressLog log = ref.log();
			if (log == null) {
				return Integer.MIN_VALUE;
			}
			final long interval = log.getLastInterval(ref.lane(log));
			return interval == Long.MIN_VALUE ? Integer.MIN_VALUE : (int) Math.min(Integer.MAX_VALUE, interval / 1000);
		}
	}

	private static final class SavedTotal extends ProbeableInteger {
		private final MainState state;
		private final int side;
		private final int offset;
		private final boolean today;

		SavedTotal(MainState state, int side, int offset, boolean today) {
			this.state = state;
			this.side = side;
			this.offset = offset;
			this.today = today;
		}

		@Override
		protected int value() {
			if (!(state instanceof BMSPlayer player)) {
				return 0;
			}
			final KeyPressStats stats = player.getKeyPressStats(0);
			if (stats == null) {
				return 0;
			}
			return (int) Math.min(Integer.MAX_VALUE, stats.getCount(player.getKeyPressLog(0), side, offset, today));
		}
	}

	/** 直近のスロットで、押下間隔がしきい値未満だった最も新しい押下の時刻 / Latest press in the slots whose interval was under the threshold */
	private static final class ChatterTimer extends TimerUtility.ProbeableTimer {
		private final LaneRef ref;
		private final long thresholdMicro;

		ChatterTimer(LaneRef ref, long thresholdMicro) {
			this.ref = ref;
			this.thresholdMicro = thresholdMicro;
		}

		@Override
		protected long micro() {
			final KeyPressLog log = ref.log();
			if (log == null) {
				return Long.MIN_VALUE;
			}
			final int lane = ref.lane(log);
			long latest = Long.MIN_VALUE;
			for (int slot = 0; slot < KeyPressLog.SLOTS; slot++) {
				final long interval = log.getSlotInterval(lane, slot);
				if (interval != Long.MIN_VALUE && interval < thresholdMicro) {
					latest = Math.max(latest, log.getPressTime(lane, slot));
				}
			}
			return latest;
		}

		@Override
		protected boolean isDefinitelyOff() {
			return micro() == Long.MIN_VALUE;
		}

		@Override
		protected boolean isRepeatable() {
			return true;
		}
	}
}
