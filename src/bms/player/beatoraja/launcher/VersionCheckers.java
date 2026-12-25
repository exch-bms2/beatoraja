package bms.player.beatoraja.launcher;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.IRConfig;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ir.IRConnection;
import bms.player.beatoraja.ir.IRConnectionManager;
import bms.player.beatoraja.ir.IRResponse;
import bms.player.beatoraja.ir.IRVersionInfo;

/** ランチャーに表示する最新版の情報の取得元 / Where the launcher gets the latest version from. */
public final class VersionCheckers {

	private static VersionChecker version;

	private VersionCheckers() {
	}

	public static VersionChecker get() {
		if(version == null) {
			version = new CompositeVersionChecker();
		}
		return version;
	}

	public static void set(VersionChecker version) {
		if(version != null) {
			VersionCheckers.version = version;
		}
	}

	private static class CompositeVersionChecker implements VersionChecker {

		private String dlurl;
		private String message;

		public String getMessage() {
			if(message == null) {
				getInformation();
			}
			return message;
		}

		public String getDownloadURL() {
			if(message == null) {
				getInformation();
			}
			return dlurl;
		}

		private void getInformation() {
			VersionChecker github = new GithubVersionChecker();
			message = github.getMessage();
			dlurl = github.getDownloadURL();

			IRVersionInfo irVersion = getIRVersionInfo();
			if(irVersion != null) {
				message = getIRVersionMessage(irVersion);
				dlurl = irVersion.downloadURL;
			}
		}

		private IRVersionInfo getIRVersionInfo() {
			Config config = Config.read();
			PlayerConfig player = PlayerConfig.readPlayerConfig(config.getPlayerpath(), config.getPlayername());
			for(IRConfig irconfig : player.getIrconfig()) {
				if(irconfig == null || irconfig.getIrname() == null || irconfig.getIrname().length() == 0) {
					continue;
				}
				IRConnection ir = IRConnectionManager.getIRConnection(irconfig.getIrname());
				if(ir == null) {
					continue;
				}
				try {
					IRResponse<IRVersionInfo> response = ir.getVersionInfo(MainController.getVersion());
					if(response.isSucceeded() && response.getData() != null) {
						return response.getData();
					}
					if(response.getMessage() != null && response.getMessage().length() > 0
							&& !"Not supported".equals(response.getMessage())) {
						Logger.getGlobal().warning("IR version取得失敗 - " + irconfig.getIrname() + " : "
								+ response.getMessage());
					}
				} finally {
					IRConnectionManager.close(ir);
				}
			}
			return null;
		}

		private String getIRVersionMessage(IRVersionInfo version) {
			if(version.message != null && version.message.length() > 0) {
				return version.message;
			}
			if(version.version != null && version.version.length() > 0
					&& !MainController.getVersion().contains(version.version)) {
				return String.format("最新版[%s]を利用可能です。", version.version);
			}
			return "最新版を利用中です";
		}
	}

	private static class GithubVersionChecker implements VersionChecker {
		private static final Pattern RELEASE_NAME = Pattern.compile("\\\"name\\\"\\s*:\\s*\\\"((?:\\\\\\\\.|[^\\\"\\\\\\\\])*)\\\"");

		private String dlurl;
		private String message;

		public String getMessage() {
			if(message == null) {
				getInformation();
			}
			return message;
		}

		public String getDownloadURL() {
			if(message == null) {
				getInformation();
			}
			return dlurl;
		}

		private void getInformation() {
			try {
				URL url = new URL("https://api.github.com/repos/exch-bms2/beatoraja/releases/latest");
				URLConnection connection = url.openConnection();
				connection.setConnectTimeout(5000);
				connection.setReadTimeout(5000);
				connection.setRequestProperty("Accept", "application/vnd.github+json");
				connection.setRequestProperty("User-Agent", "beatoraja-version-checker");
				final String name = getReleaseName(connection);
				if (MainController.getVersion().contains(name)) {
					message = "最新版を利用中です";
				} else {
					message = String.format("最新版[%s]を利用可能です。", name);
					dlurl = "https://mocha-repository.info/download/beatoraja" + name + ".zip";
				}
			} catch (Exception | LinkageError e) {
				Logger.getGlobal().warning("最新版URL取得時例外:" + e.getMessage());
				message = "バージョン情報を取得できませんでした";
			}
		}

		private String getReleaseName(URLConnection connection) throws IOException {
			StringBuilder response = new StringBuilder();
			try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
				char[] buffer = new char[4096];
				for (int length; (length = reader.read(buffer)) >= 0;) {
					response.append(buffer, 0, length);
				}
			}

			Matcher matcher = RELEASE_NAME.matcher(response);
			if (!matcher.find()) {
				throw new IOException("GitHub release response does not contain a name");
			}
			return matcher.group(1).replace("\\\\\"", "\"").replace("\\\\\\\\", "\\");
		}
	}
}
