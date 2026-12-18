package bms.player.beatoraja.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.launcher.SkinConfigurationView;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.lr2.LR2SkinHeaderLoader;

/**
 * 読めない LR2 スキンが 1 つあっても、スキン一覧(ランチャーとゲーム内の設定画面)が作れることを確かめる。
 *
 * One unreadable LR2 skin must not stop the skin lists of the launcher and of the in-game settings screen.
 */
public final class BrokenSkinHeaderTest {

	private BrokenSkinHeaderTest() {
	}

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("broken-skin-header");
		try {
			// UTF-8 で保存した LR2 スキン。Shift_JIS としては読めないバイトを含む。 / Saved as UTF-8: not valid MS932.
			Path utf8 = root.resolve("utf8/utf8.lr2skin");
			Files.createDirectories(utf8.getParent());
			Files.writeString(utf8, "#INFORMATION,0,テストスキン 七鍵盤 表示用,作者\r\n#CUSTOMOPTION,スコアグラフ,900,左側,右側\r\n",
					StandardCharsets.UTF_8);
			// 名前のない #INFORMATION 行。 / An #INFORMATION line without name or author.
			Path nameless = root.resolve("nameless/nameless.lr2skin");
			Files.createDirectories(nameless.getParent());
			Files.writeString(nameless, "#INFORMATION,0\r\n");
			// 読める LR2 スキン。 / A readable skin that must stay listed.
			Path good = root.resolve("good/good.lr2skin");
			Files.createDirectories(good.getParent());
			Files.write(good, "#INFORMATION,0,良いスキン,作者\r\n".getBytes("MS932"));

			var config = new Config();
			config.setSkinpath(root.toString());

			SkinHeader header = new LR2SkinHeaderLoader(config).loadSkin(utf8, null);
			check(header.getSkinType() == SkinType.PLAY_7KEYS, "A UTF-8 LR2 skin is read like LR2 does, with its type");
			check(header.getCustomOptions().length > 0, "Lines after the undecodable bytes are still read");
			check("".equals(new LR2SkinHeaderLoader(config).loadSkin(nameless, null).getName()),
					"A header without a name gets an empty name");

			var view = KeyboardQueueTestSupport.allocate(SkinConfigurationView.class);
			var launcherHeaders = new ArrayList<SkinHeader>();
			KeyboardQueueTestSupport.set(view, SkinConfigurationView.class, "skinheader", launcherHeaders);
			view.update(config);
			checkListed(launcherHeaders, "launcher");

			var screen = KeyboardQueueTestSupport.allocate(SkinConfiguration.class);
			var main = KeyboardQueueTestSupport.allocate(MainController.class);
			KeyboardQueueTestSupport.set(main, MainController.class, "config", config);
			KeyboardQueueTestSupport.set(screen, MainState.class, "main", main);
			screen.loadAllSkins(root);
			@SuppressWarnings("unchecked")
			var screenHeaders = (List<SkinHeader>) field(screen, "allSkins");
			checkListed(screenHeaders, "in-game settings");
			System.out.println("BrokenSkinHeaderTest passed");
		} finally {
			TestFiles.deleteTree(root);
		}
	}

	private static void checkListed(List<SkinHeader> headers, String where) {
		for (String name : new String[] { "utf8.lr2skin", "nameless.lr2skin", "good.lr2skin" }) {
			check(headers.stream().anyMatch(h -> h.getPath().getFileName().toString().equals(name)),
					name + " is listed by the " + where + " skin list");
		}
	}

	private static Object field(Object target, String name) throws ReflectiveOperationException {
		var field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(target);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
