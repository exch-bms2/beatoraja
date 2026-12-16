package bms.player.beatoraja.stream;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

import bms.player.beatoraja.MessageRenderer;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.stream.command.StreamCommand;
import bms.player.beatoraja.stream.command.StreamRequestCommand;

/**
 * beatoraja パイプで受け取った文字列処理
 */
public class StreamController {
    StreamCommand[] commands;
    BufferedReader pipeBuffer;
    Thread polling;
    boolean isActive = false;
    MusicSelector selector;
    MessageRenderer notifier;

    public StreamController(MusicSelector selector, MessageRenderer notifier) {
        this(selector, notifier, openPipe());
    }

    /** @param pipe パイプが開けなければ null */
    StreamController(MusicSelector selector, MessageRenderer notifier, BufferedReader pipe) {
        this.selector = selector;
        this.notifier = notifier;
        commands = new StreamCommand[] { new StreamRequestCommand(this.selector, this.notifier) };
        pipeBuffer = pipe;
        if (pipe != null) {
            isActive = true;
        } else {
            dispose();
        }
    }

    private static BufferedReader openPipe() {
        try {
            return new BufferedReader(new FileReader("\\\\.\\pipe\\beatoraja"));
        } catch (IOException e) {
            Logger.getGlobal().warning("リクエスト用のパイプを開けません : " + e.getMessage());
            return null;
        }
    }

    public void run() {
        if (pipeBuffer == null) {
            return;
        }
        polling = new Thread(() -> {
            try {
                String line = null;
                while (!Thread.interrupted() && (line = pipeBuffer.readLine()) != null) {
                    Logger.getGlobal().info("受信:" + line);
                    try {
                        execute(line);
                    } catch (RuntimeException e) {
                        Logger.getGlobal().log(Level.WARNING, "リクエストを処理できませんでした", e);
                    }
                }
            } catch (IOException e) {
                Logger.getGlobal().warning("リクエスト用のパイプを読めなくなりました : " + e.getMessage());
            }
        }, "stream-pipe");
        // 何も送られてこないパイプの readLine は中断できない。 / A read from a silent pipe cannot be interrupted.
        polling.setDaemon(true);
        polling.start();
    }

    public void dispose() {
        final boolean reading = polling != null && polling.isAlive();
        if (polling != null) {
            polling.interrupt();
            polling = null;
        }
        // 読み込み中の BufferedReader を閉じると、次の行が届くまで待たされる。 / Closing while a read is in progress waits for the next line.
        if (pipeBuffer != null && !reading) {
            try {
                pipeBuffer.close();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        for(int i = 0; i < commands.length; i++) {
            commands[i].dispose();
        }
        Logger.getGlobal().info("パイプリソース破棄完了");
    }

    private void execute(String line) {
        for(int i = 0; i < commands.length; i++) {
            String cmd = commands[i].COMMAND_STRING + " ";
            String[] splitLine = line.split(cmd);
            String data = splitLine.length == 2 ? splitLine[1] : "";
            commands[i].run(data);
        }
    }

}
