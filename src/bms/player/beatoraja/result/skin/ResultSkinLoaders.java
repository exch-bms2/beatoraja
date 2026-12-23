package bms.player.beatoraja.result.skin;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.skin.ScreenSkinLoaders;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkinObjectLoader;
import bms.player.beatoraja.skin.json.ListSource;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;
import java.util.Map;

/** リザルト画面とコースリザルト画面のスキンの読み込み処理 */
public final class ResultSkinLoaders implements ScreenSkinLoaders {
	@Override
	public boolean supports(SkinType type) {
		return type == SkinType.RESULT || type == SkinType.COURSE_RESULT;
	}

	@Override
	public JsonSkinObjectLoader<?> createJsonLoader(SkinType type, JSONSkinLoader loader) {
		return type == SkinType.RESULT ? new JsonResultSkinObjectLoader(loader) : new JsonCourseResultSkinObjectLoader(loader);
	}

	@Override
	public LR2SkinCSVLoader<?> createLr2Loader(SkinType type, Resolution src, Config config) {
		return type == SkinType.RESULT ? new LR2ResultSkinLoader(src, config) : new LR2CourseResultSkinLoader(src, config);
	}

	@Override
	public Map<String, ListSource> listSources() {
		return Map.of("ranking", new RankingListSource());
	}
}
