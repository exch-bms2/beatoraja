package bms.player.beatoraja.skin.property;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.song.SongData;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;
import static bms.player.beatoraja.skin.SkinProperty.*;

/**
 * スキン読み込み中(BMSPlayer.create() が players を登録する前)に Lua から読まれるプロパティが例外を出さないこと。
 * ModernChic は背景の生成中に総ノーツ数を読み、例外で背景ごと pcall に捨てられていた。
 *
 * Properties that Lua skins read while the play skin loads, before BMSPlayer.create() registers the players,
 * must not throw. ModernChic reads the total notes while building its background, and the exception made its
 * pcall discard the whole background.
 */
public final class PlayerNotReadyPropertyTest {
    public static void main(String[] args) throws Exception {
        var model = new BMSModel();
        model.setMode(Mode.BEAT_7K);
        var song = new SongData();
        song.setNotes(1234);
        var config = new PlayerConfig();
        config.setGauge(3);

        var resource = allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "model", model);
        set(resource, PlayerResource.class, "songdata", song);
        set(resource, PlayerResource.class, "pconfig", config);
        var main = allocate(MainController.class);
        set(main, MainController.class, "resource", resource);

        var player = allocate(BMSPlayer.class);
        set(player, BMSPlayer.class, "model", model);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[1]);
        set(player, MainState.class, "main", main);
        set(player, MainState.class, "resource", resource);

        check(!player.isPlayerReady() && !player.isPlayerReady(0), "Players are not ready before create() registers them");
        check(!player.isPlayerReady(1) && !player.isPlayerReady(-1), "Out-of-range players are never ready");

        check(IntegerPropertyFactory.getIntegerProperty(NUMBER_TOTALNOTES).get(player) == 1234,
                "Total notes fall back to the song data while the skin loads");
        check(IntegerPropertyFactory.getImageIndexProperty(40).get(player) == 3,
                "Gauge type falls back to the configured gauge while the skin loads");
        for (int id : new int[]{NUMBER_LANECOVER1, NUMBER_GROOVEGAUGE, NUMBER_GROOVEGAUGE_AFTERDOT, 160}) {
            check(IntegerPropertyFactory.getIntegerProperty(id).get(player) == Integer.MIN_VALUE,
                    "Integer property " + id + " reports no value while the skin loads");
        }
        for (int id : new int[]{42, 43, 1046, OPTION_LANECOVER1_ON}) {
            check(!BooleanPropertyFactory.getBooleanProperty(id).get(player),
                    "Boolean property " + id + " is false while the skin loads");
        }
        FloatPropertyFactory.getFloatProperty(1107).get(player);
        System.out.println("PlayerNotReadyPropertyTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
