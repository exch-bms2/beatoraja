package bms.player.beatoraja.skin;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.Resolution;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkinObjectLoader;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;

/**
 * 画面ごとのスキンの読み込み処理。
 *
 * <p>選曲バーや譜面のように画面が持つオブジェクトを作るため、実装は各画面のパッケージにある。
 * META-INF/services に登録し、どの SkinType もちょうど 1 つの実装が受け持つ。
 */
public interface ScreenSkinLoaders {
	/** この画面のスキンか */
	boolean supports(SkinType type);

	JsonSkinObjectLoader<?> createJsonLoader(SkinType type, JSONSkinLoader loader);

	/** LR2 形式のスキンがない種類なら null */
	LR2SkinCSVLoader<?> createLr2Loader(SkinType type, Resolution src, Config config);

	static ScreenSkinLoaders of(SkinType type) {
		return Installed.BY_TYPE.get(type);
	}

	final class Installed {
		private static final Map<SkinType, ScreenSkinLoaders> BY_TYPE = load();

		private Installed() {}

		private static Map<SkinType, ScreenSkinLoaders> load() {
			// The loader of this class also works where the context class loader is a plugin's.
			List<ScreenSkinLoaders> all = ServiceLoader.load(ScreenSkinLoaders.class, ScreenSkinLoaders.class.getClassLoader())
					.stream().map(ServiceLoader.Provider::get).toList();
			var result = new EnumMap<SkinType, ScreenSkinLoaders>(SkinType.class);
			for (SkinType type : SkinType.values()) {
				List<ScreenSkinLoaders> found = all.stream().filter(loaders -> loaders.supports(type)).toList();
				if (found.size() != 1)
					throw new IllegalStateException(found.size() + " skin loaders found for " + type
							+ ", expected 1 in META-INF/services/" + ScreenSkinLoaders.class.getName());
				result.put(type, found.get(0));
			}
			return result;
		}
	}
}
