package bms.player.beatoraja.preview;

import java.util.function.Supplier;

/**
 * スキンプレビューの処理中かどうか(スレッドごと)。
 *
 * <p>プレビューのスキン読み込みと描画はこのスコープの中で行う。音の再生・設定やスコアの保存・IR送信などの入口は
 * {@link #blocks(String)} を確認し、プレビュー中なら何もしない。</p>
 */
public final class PreviewGuard {

	private static final ThreadLocal<PreviewSandbox> CURRENT = new ThreadLocal<>();

	private PreviewGuard() {
	}

	/** プレビュー中ならその隔離環境、そうでなければ null */
	public static PreviewSandbox current() {
		return CURRENT.get();
	}

	public static boolean isActive() {
		return CURRENT.get() != null;
	}

	/**
	 * 副作用のある処理の入口で呼ぶ。プレビュー中なら記録して true を返すので、呼び出し側は処理をせずに戻る。
	 *
	 * @param action 止めた処理の名前(記録・テスト用)
	 */
	public static boolean blocks(String action) {
		final PreviewSandbox sandbox = CURRENT.get();
		if (sandbox == null) {
			return false;
		}
		sandbox.recordBlocked(action);
		return true;
	}

	public static void run(PreviewSandbox sandbox, Runnable action) {
		call(sandbox, () -> {
			action.run();
			return null;
		});
	}

	public static <T> T call(PreviewSandbox sandbox, Supplier<T> action) {
		final PreviewSandbox previous = CURRENT.get();
		CURRENT.set(sandbox);
		try {
			return action.get();
		} finally {
			if (previous == null) {
				CURRENT.remove();
			} else {
				CURRENT.set(previous);
			}
		}
	}
}
