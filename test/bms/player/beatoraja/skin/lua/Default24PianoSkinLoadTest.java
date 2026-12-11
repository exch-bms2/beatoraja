package bms.player.beatoraja.skin.lua;

import java.lang.reflect.Field;
import java.nio.file.Path;

import com.badlogic.gdx.utils.GdxNativesLoader;

import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.play.SkinGauge;
import bms.player.beatoraja.play.SkinJudge;
import bms.player.beatoraja.play.SkinNote;
import bms.player.beatoraja.skin.MockTextureEnvironment;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.play.SkinBGA;

/**
 * Loads the default 24KEYS / 24KEYS DOUBLE piano skins (skin/default/play24) the way the game does: Lua header and
 * main, Lua-table conversion and the JSON object loader, with the real PNG files decoded and GL mocked.
 */
public final class Default24PianoSkinLoadTest {

	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		try (MockTextureEnvironment ignored = new MockTextureEnvironment()) {
			check(Path.of("skin/default/play24/play24.luaskin"), SkinType.PLAY_24KEYS, 26, 1);
			check(Path.of("skin/default/play24/play24double.luaskin"), SkinType.PLAY_24KEYS_DOUBLE, 52, 2);
		}
		System.out.println("Default24PianoSkinLoadTest passed");
	}

	private static void check(Path path, SkinType type, int lanes, int judges) throws Exception {
		SkinHeader header = LuaSkinLoader.loadSandboxedHeader(path);
		require(header != null, path + ": header loads in the skin configuration sandbox");
		require(header.getSkinType() == type, path + ": header type " + header.getSkinType());

		LuaSkinLoader loader = new LuaSkinLoader();
		Skin skin = loader.loadSkin(path, type, new SkinConfig.Property());
		require(skin != null, path + ": skin loads");
		try {
			int notes = 0, judge = 0, gauge = 0, bga = 0;
			for (SkinObject object : skin.getAllSkinObjects()) {
				if (object instanceof SkinNote note) {
					notes++;
					require(laneCount(note) == lanes, path + ": lanes " + laneCount(note));
				}
				if (object instanceof SkinJudge) judge++;
				if (object instanceof SkinGauge) gauge++;
				if (object instanceof SkinBGA) bga++;
			}
			require(notes == 1, path + ": one note object");
			require(judge == judges, path + ": judges " + judge);
			require(gauge == 1, path + ": gauge");
			require(bga == 1, path + ": BGA");
			System.out.println(path + ": " + skin.getAllSkinObjects().length + " objects");
		} finally {
			skin.dispose();
		}
	}

	private static int laneCount(SkinNote note) throws Exception {
		Field f = SkinNote.class.getDeclaredField("lanes");
		f.setAccessible(true);
		Object[] value = (Object[]) f.get(note);
		return value != null ? value.length : 0;
	}

	private static void require(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
