package bms.player.beatoraja.diagnostics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.logging.Logger;

import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;

/**
 * 1 フレームあたりの描画命令(SpriteBatch の flush)の数と、その原因(テクスチャ切り替え・合成方法・シェーダー・行列・end)を数える。
 * 既定では無効。-Dbeatoraja.drawDiagnostics=true(Gradle では -PdrawDiagnostics=true)で有効にすると、MainController が
 * 数える SpriteBatch を使う。状態の訪問ごとに、最初の 3 秒を除いて集計し、状態が変わるときにログと luadiag/draw-<時刻>.txt へ書く。
 *
 * Counts SpriteBatch flushes (draw calls) per frame and their cause: texture switch, blend change, shader, matrix or end.
 * Disabled by default; -Dbeatoraja.drawDiagnostics=true (-PdrawDiagnostics=true) makes MainController use the counting
 * batch. Each state visit is aggregated after a 3 s warmup and reported to the log and luadiag/draw-<time>.txt on change.
 */
public final class DrawDiagnostics {

	public static final String PROPERTY = "beatoraja.drawDiagnostics";
	private static final boolean ENABLED = Boolean.getBoolean(PROPERTY);
	private static final long WARMUP_NANOS = Long.getLong(PROPERTY + ".warmupMillis", 3000L) * 1_000_000L;
	private static final Map<Texture, String> LABELS = Collections.synchronizedMap(new WeakHashMap<>());

	private static Batch batch;
	private static String state;
	private static long stateStart;
	private static int visit;
	private static Path output;

	private DrawDiagnostics() {
	}

	public static boolean enabled() {
		return ENABLED;
	}

	/** 有効なら数える SpriteBatch、無効なら通常の SpriteBatch。 / The counting batch when enabled, otherwise a plain one. */
	public static SpriteBatch createBatch() {
		if (!ENABLED) {
			return new SpriteBatch();
		}
		batch = new Batch();
		Logger.getGlobal().info("Draw diagnostics enabled");
		return batch;
	}

	/** テクスチャに名前を付ける(スキン画像のパスなど)。無効時は何もしない。 / Names a texture (e.g. a skin image path); no-op when disabled. */
	public static void label(Texture texture, String label) {
		if (ENABLED && texture != null) {
			LABELS.put(texture, label);
		}
	}

	/** 描画の終わりに 1 回呼ぶ。 / Call once at the end of each rendered frame. */
	public static void frameRendered(String stateName) {
		if (batch == null) {
			return;
		}
		final long now = System.nanoTime();
		if (!stateName.equals(state)) {
			report();
			state = stateName;
			stateStart = now;
			visit++;
			batch.stats = new Stats();
			batch.frame.clear();
			return;
		}
		batch.endFrame(now - stateStart >= WARMUP_NANOS);
	}

	/** 終了時に残りを書き出す。 / Writes out the last visit at shutdown. */
	public static void shutdown() {
		if (batch != null) {
			report();
			state = null;
		}
	}

	private static void report() {
		if (batch == null || state == null || batch.stats.frames == 0) {
			return;
		}
		final String text = batch.stats.format(state, visit);
		Logger.getGlobal().info(text);
		try {
			if (output == null) {
				Path dir = Path.of(System.getProperty(PROPERTY + ".output", "luadiag"));
				Files.createDirectories(dir);
				output = dir.resolve("draw-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
			}
			Files.writeString(output, text + System.lineSeparator(), StandardCharsets.UTF_8,
					java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		} catch (IOException e) {
			Logger.getGlobal().warning("Draw diagnostics output failed: " + e);
		}
	}

	static String describe(Texture texture) {
		if (texture == null) {
			return "(none)";
		}
		String label = LABELS.get(texture);
		return (label != null ? label : "texture") + " " + texture.getWidth() + "x" + texture.getHeight();
	}

	enum Cause { TEXTURE, BLEND, SHADER, MATRIX, END, OTHER }

	/** 1 状態の訪問の集計。 / Totals for one state visit. */
	static final class Stats {
		long frames;
		long flushes;
		int maxFlushes;
		final long[] byCause = new long[Cause.values().length];
		long switches;
		long distinctTextures;
		final Map<Texture, Map<Texture, long[]>> transitions = new IdentityHashMap<>();
		final Map<Texture, long[]> switchIns = new IdentityHashMap<>();
		/** 上のどれでもない flush の呼び出し元(直接の flush・バッファー満杯)。 / Callers of other flushes (direct calls, full buffer). */
		final Map<String, long[]> otherCallers = new HashMap<>();

		String format(String state, int visit) {
			StringBuilder sb = new StringBuilder();
			double f = Math.max(1, frames);
			sb.append(String.format("=== Draw diagnostics: state=%s visit=%d frames=%d ===%n", state, visit, frames));
			sb.append(String.format("flushes/frame: mean %.1f max %d%n", flushes / f, maxFlushes));
			sb.append("  by cause/frame:");
			for (Cause c : Cause.values()) sb.append(String.format(" %s=%.1f", c.name().toLowerCase(Locale.ROOT), byCause[c.ordinal()] / f));
			sb.append(String.format("%ntexture switches/frame: %.1f, distinct textures/frame: %.1f%n", switches / f, distinctTextures / f));
			List<Object[]> pairs = new ArrayList<>();
			transitions.forEach((from, tos) -> tos.forEach((to, n) -> pairs.add(new Object[] { from, to, n[0] })));
			pairs.sort((a, b) -> Long.compare((long) b[2], (long) a[2]));
			sb.append("top switches (per frame):").append(System.lineSeparator());
			for (Object[] p : pairs.subList(0, Math.min(15, pairs.size()))) {
				sb.append(String.format("  %6.2f  %s -> %s%n", (long) p[2] / f, describe((Texture) p[0]), describe((Texture) p[1])));
			}
			List<Map.Entry<String, long[]>> others = new ArrayList<>(otherCallers.entrySet());
			others.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
			sb.append("other flushes by caller (per frame):").append(System.lineSeparator());
			for (Map.Entry<String, long[]> e : others.subList(0, Math.min(12, others.size()))) {
				sb.append(String.format("  %6.2f  %s%n", e.getValue()[0] / f, e.getKey()));
			}
			List<Map.Entry<Texture, long[]>> ins = new ArrayList<>(switchIns.entrySet());
			ins.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
			sb.append("textures switched to most (per frame):").append(System.lineSeparator());
			for (Map.Entry<Texture, long[]> e : ins.subList(0, Math.min(15, ins.size()))) {
				sb.append(String.format("  %6.2f  %s%n", e.getValue()[0] / f, describe(e.getKey())));
			}
			return sb.toString();
		}
	}

	/**
	 * 数える SpriteBatch。libGDX の lastTexture・idx はパッケージ内からしか見えないので、今のテクスチャは自前で追い、
	 * 描画命令の数は renderCalls(begin で 0 に戻る)の増え方で数える。
	 * Counting SpriteBatch. libGDX's lastTexture and idx are package-private, so the current texture is tracked here and
	 * draw calls are counted from renderCalls (reset by begin()).
	 */
	static final class Batch extends SpriteBatch {
		Stats stats = new Stats();
		/** このフレームの切り替え(確定前)。 / This frame's switches, committed at frame end. */
		final List<Texture[]> frame = new ArrayList<>();
		private final Map<Texture, Boolean> frameTextures = new IdentityHashMap<>();
		private Texture current;
		private long frameFlushes;
		private final long[] frameByCause = new long[Cause.values().length];

		/** 原因が分かっている呼び出しの中(その中の flush は数え済み)。 / Inside an attributed call; its flushes are already counted. */
		private boolean attributed;
		private final Map<String, long[]> frameOthers = new HashMap<>();
		private static final StackWalker WALKER = StackWalker.getInstance();

		private void counted(Cause cause, Runnable action) {
			final boolean outer = attributed;
			attributed = true;
			final int before = renderCalls;
			try {
				action.run();
			} finally {
				attributed = outer;
			}
			if (renderCalls > before) {
				frameByCause[cause.ordinal()] += renderCalls - before;
			}
		}

		@Override
		public void flush() {
			if (attributed) {
				super.flush();
				return;
			}
			final int before = renderCalls;
			super.flush();
			if (renderCalls > before) {
				frameByCause[Cause.OTHER.ordinal()] += renderCalls - before;
				frameOthers.computeIfAbsent(caller(), k -> new long[1])[0] += renderCalls - before;
			}
		}

		/** draw の中からならバッファー満杯。最初の beatoraja 側の呼び出し元を返す。 / From inside draw it is a full buffer; returns the first beatoraja caller. */
		private static String caller() {
			return WALKER.walk(frames -> {
				boolean full = false;
				for (var it = frames.iterator(); it.hasNext();) {
					StackWalker.StackFrame f = it.next();
					String c = f.getClassName();
					if (c.equals(SpriteBatch.class.getName()) && f.getMethodName().equals("draw")) full = true;
					if (c.startsWith("bms.") && !c.startsWith(DrawDiagnostics.class.getName())
							&& !c.contains("SkinObjectRenderer")) {
						return (full ? "buffer full in " : "flush from ") + c.substring(c.lastIndexOf('.') + 1) + "." + f.getMethodName() + ":" + f.getLineNumber();
					}
				}
				return full ? "buffer full" : "flush from ?";
			});
		}

		@Override
		protected void switchTexture(Texture texture) {
			final Texture from = current;
			counted(Cause.TEXTURE, () -> super.switchTexture(texture));
			frame.add(new Texture[] { from, texture });
			frameTextures.put(texture, Boolean.TRUE);
			current = texture;
		}

		@Override
		public void setBlendFunctionSeparate(int srcColor, int dstColor, int srcAlpha, int dstAlpha) {
			counted(Cause.BLEND, () -> super.setBlendFunctionSeparate(srcColor, dstColor, srcAlpha, dstAlpha));
		}

		@Override
		public void setShader(ShaderProgram shader) {
			counted(Cause.SHADER, () -> super.setShader(shader));
		}

		@Override
		public void setProjectionMatrix(Matrix4 projection) {
			counted(Cause.MATRIX, () -> super.setProjectionMatrix(projection));
		}

		@Override
		public void setTransformMatrix(Matrix4 transform) {
			counted(Cause.MATRIX, () -> super.setTransformMatrix(transform));
		}

		@Override
		public void begin() {
			super.begin();
			current = null;
		}

		@Override
		public void end() {
			counted(Cause.END, super::end);
			// begin で renderCalls が 0 に戻るので、ここで足し込む。 / begin() resets renderCalls, so accumulate here.
			frameFlushes += renderCalls;
		}

		void endFrame(boolean record) {
			if (record) {
				stats.frames++;
				stats.flushes += frameFlushes;
				stats.maxFlushes = (int) Math.max(stats.maxFlushes, frameFlushes);
				for (int i = 0; i < frameByCause.length; i++) stats.byCause[i] += frameByCause[i];
				stats.switches += frame.size();
				stats.distinctTextures += frameTextures.size();
				frameOthers.forEach((k, v) -> stats.otherCallers.computeIfAbsent(k, x -> new long[1])[0] += v[0]);
				for (Texture[] t : frame) {
					stats.transitions.computeIfAbsent(t[0], k -> new IdentityHashMap<>())
							.computeIfAbsent(t[1], k -> new long[1])[0]++;
					stats.switchIns.computeIfAbsent(t[1], k -> new long[1])[0]++;
				}
			}
			frame.clear();
			frameTextures.clear();
			frameOthers.clear();
			frameFlushes = 0;
			java.util.Arrays.fill(frameByCause, 0);
		}
	}
}
