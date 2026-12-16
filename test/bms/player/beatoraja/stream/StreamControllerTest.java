package bms.player.beatoraja.stream;

import java.io.BufferedReader;
import java.io.PipedReader;
import java.io.PipedWriter;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import bms.player.beatoraja.MainController;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.stream.command.StreamCommand;

/** A request pipe that stays silent must hold neither the start nor the end of the game. */
public final class StreamControllerTest {

	public static void main(String[] args) throws Exception {
		var main = KeyboardQueueTestSupport.allocate(MainController.class);
		KeyboardQueueTestSupport.set(main, MainController.class, "player", new PlayerConfig());
		var select = KeyboardQueueTestSupport.allocate(MusicSelector.class);
		KeyboardQueueTestSupport.set(select, MainState.class, "main", main);

		var writer = new PipedWriter();
		var controller = new StreamController(select, null, new BufferedReader(new PipedReader(writer)));
		within("Starts while nothing is sent", controller::run);
		var received = new CountDownLatch(2);
		controller.commands = new StreamCommand[] { new StreamCommand() {
			{ COMMAND_STRING = "!!req"; }
			@Override public void run(String data) { received.countDown(); throw new IllegalStateException("Synthetic command failure"); }
			@Override public void dispose() { }
		} };
		writer.write("!!req a\n!!req b\n");
		writer.flush();
		check(received.await(5, TimeUnit.SECONDS), "A failed command does not stop the next one");
		within("Ends while nothing is sent", controller::dispose);

		within("Without a pipe", () -> {
			var none = new StreamController(select, null, null);
			none.run();
			none.dispose();
		});
		System.out.println("StreamControllerTest passed");
		System.exit(0);
	}

	private static void within(String name, Runnable action) throws Exception {
		var thread = new Thread(action);
		thread.setDaemon(true);
		thread.start();
		thread.join(Duration.ofSeconds(5).toMillis());
		check(!thread.isAlive(), name);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
