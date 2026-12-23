package bms.player.beatoraja.result.skin;

import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.json.*;

public class JsonCourseResultSkinObjectLoader extends JsonSkinObjectLoader<CourseResultSkin> {

	public JsonCourseResultSkinObjectLoader(JSONSkinLoader loader) {
		super(loader);
	}

	@Override
	public CourseResultSkin getSkin(SkinHeader header) {
		return new CourseResultSkin(header);
	}

}
