package bms.player.beatoraja.stream.command;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;

import bms.player.beatoraja.MainController;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.MessageRenderer;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;

/**
 * 配信リクエストが届いた順に並び、上限を超えたら古いものから外れること、
 * リクエスト済みの曲を「追加」と知らせないことを確かめる。
 *
 * Stream requests keep their arrival order and drop the oldest past the limit, and a repeated request is not
 * announced as added.
 */
public final class StreamRequestCommandTest {

	private static final List<String> messages = Collections.synchronizedList(new ArrayList<>());

	/** 届いた知らせを記録する / Records the messages shown */
	static final class RecordingRenderer extends MessageRenderer {
		RecordingRenderer() {
			super(null);
		}

		@Override
		public Message addMessage(String text, int time, Color color, int type) {
			messages.add(text);
			return null;
		}
	}

	private StreamRequestCommandTest() {
	}

	public static void main(String[] args) throws Exception {
		Gdx.app = (Application) Proxy.newProxyInstance(Application.class.getClassLoader(),
				new Class<?>[] { Application.class }, (proxy, method, arguments) -> null);
		var main = KeyboardQueueTestSupport.allocate(MainController.class);
		var config = new PlayerConfig();
		config.setMaxRequestCount(2);
		KeyboardQueueTestSupport.set(main, MainController.class, "player", config);
		var select = KeyboardQueueTestSupport.allocate(MusicSelector.class);
		KeyboardQueueTestSupport.set(select, MainState.class, "main", main);
		SongDatabaseAccessor songs = (SongDatabaseAccessor) Proxy.newProxyInstance(SongDatabaseAccessor.class.getClassLoader(),
				new Class<?>[] { SongDatabaseAccessor.class }, (proxy, method, arguments) -> {
					if (method.getName().equals("getSongDatas") && arguments.length == 1 && arguments[0] instanceof String[] hashes) {
						var song = new SongData();
						song.setSha256(hashes[0]);
						song.setTitle(hashes[0].substring(0, 1));
						return new SongData[] { song };
					}
					return null;
				});
		KeyboardQueueTestSupport.set(select, MusicSelector.class, "songdb", songs);
		var notifier = KeyboardQueueTestSupport.allocate(RecordingRenderer.class);

		var command = new StreamRequestCommand(select, notifier);
		try {
			// プレイ中(選曲画面の外)に A, B, C が届く / A, B and C arrive during play
			KeyboardQueueTestSupport.set(main, MainController.class, "current", null);
			for (String title : new String[] { "A", "B", "C" }) {
				command.run(title.repeat(64));
			}
			check(messages.equals(List.of("リクエスト追加: A", "リクエスト追加: B", "リクエスト追加: C")),
					"Each new request is announced once: " + messages);
			messages.clear();
			command.run("B".repeat(64));
			check(messages.equals(List.of("B はリクエスト済です")), "A repeated request is not announced as added: " + messages);

			KeyboardQueueTestSupport.set(main, MainController.class, "current", select);
			String shown = "";
			for (long deadline = System.nanoTime() + 5_000_000_000L; System.nanoTime() < deadline; Thread.sleep(20)) {
				shown = requests(command);
				if (shown.length() >= 2) break;
			}
			Thread.sleep(300);
			shown = requests(command);
			check(shown.equals("BC"), "With a limit of 2, the two latest requests stay in arrival order: " + shown);
		} finally {
			command.dispose();
		}
		System.out.println("StreamRequestCommandTest passed");
	}

	@SuppressWarnings("unchecked")
	private static String requests(StreamRequestCommand command) throws Exception {
		var updaterField = StreamRequestCommand.class.getDeclaredField("updater");
		updaterField.setAccessible(true);
		Object updater = updaterField.get(command);
		var songsField = updater.getClass().getDeclaredField("songDatas");
		songsField.setAccessible(true);
		var list = (List<SongData>) songsField.get(updater);
		var shown = new StringBuilder();
		for (SongData song : list.toArray(new SongData[0])) shown.append(song.getTitle());
		return shown.toString();
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
