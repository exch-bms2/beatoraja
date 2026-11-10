package bms.player.beatoraja.skin;

import java.util.IdentityHashMap;
import java.util.List;

import com.badlogic.gdx.utils.Disposable;

/**
 * 所有するフォント資源の解放。借りている資源は渡してはいけない。
 * Cleanup for owned font resources; borrowed resources must never be passed here.
 */
final class FontResourceDisposer {

	private FontResourceDisposer() {
	}

	/**
	 * 所有資源を同一性ごとに一度ずつ解放し、実行時例外はまとめて最後に IllegalStateException として報告する。
	 * 失敗したネイティブ解放は再試行しない。呼び出し前に所有者が参照を切り離しておくこと。
	 * Attempts every owned resource once by identity and reports all runtime failures afterwards.
	 * A failed native disposal is not retried. The owner must detach its references before calling.
	 */
	static void disposeAll(Disposable[] fallbacks, Disposable primary) {
		var attempted = new IdentityHashMap<Disposable, Boolean>();
		RuntimeException failure = null;
		for (var resource : fallbacks) {
			failure = disposeOne(resource, attempted, failure);
		}
		failure = disposeOne(primary, attempted, failure);
		if (failure != null) {
			throw failure;
		}
	}

	/**
	 * 一覧で渡された所有資源を {@link #disposeAll(Disposable[], Disposable)} と同じ規則で解放する。
	 * Disposes a list of owned resources under the same rule as {@link #disposeAll(Disposable[], Disposable)}.
	 */
	static void disposeAll(List<Disposable> resources) {
		disposeAll(resources.toArray(new Disposable[0]), null);
	}

	private static RuntimeException disposeOne(Disposable resource,
			IdentityHashMap<Disposable, Boolean> attempted, RuntimeException failure) {
		if (resource == null || attempted.put(resource, Boolean.TRUE) != null) {
			return failure;
		}
		try {
			resource.dispose();
		} catch (RuntimeException cause) {
			if (failure == null) {
				failure = new IllegalStateException("Owned font resource cleanup failed");
			}
			failure.addSuppressed(cause);
		}
		return failure;
	}
}
