package bms.player.beatoraja.skin;

import bms.player.beatoraja.skin.json.ListSource;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.util.Resolution;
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

	/** JSON / Lua スキンの list から使える、この画面の一覧(source の名前ごと) */
	default Map<String, ListSource> listSources() {
		return Map.of();
	}

	/** なければ null */
	static ListSource listSource(String name) {
		return Installed.LISTS.get(name);
	}

	static ScreenSkinLoaders of(SkinType type) {
		return Installed.BY_TYPE.get(type);
	}

	final class Installed {
		private static final List<ScreenSkinLoaders> ALL = ServiceLoader
				// The loader of this class also works where the context class loader is a plugin's.
				.load(ScreenSkinLoaders.class, ScreenSkinLoaders.class.getClassLoader())
				.stream().map(ServiceLoader.Provider::get).toList();
		private static final Map<SkinType, ScreenSkinLoaders> BY_TYPE = byType();
		private static final Map<String, ListSource> LISTS = lists();

		private Installed() {}

		private static Map<SkinType, ScreenSkinLoaders> byType() {
			var result = new EnumMap<SkinType, ScreenSkinLoaders>(SkinType.class);
			for (SkinType type : SkinType.values()) {
				List<ScreenSkinLoaders> found = ALL.stream().filter(loaders -> loaders.supports(type)).toList();
				if (found.size() != 1)
					throw new IllegalStateException(found.size() + " skin loaders found for " + type
							+ ", expected 1 in META-INF/services/" + ScreenSkinLoaders.class.getName());
				result.put(type, found.get(0));
			}
			return result;
		}

		private static Map<String, ListSource> lists() {
			var result = new HashMap<String, ListSource>();
			for (ScreenSkinLoaders loaders : ALL)
				loaders.listSources().forEach((name, source) -> {
					if (result.put(name, source) != null) throw new IllegalStateException("Repeated list source " + name);
				});
			return result;
		}
	}
}
