package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayConfig;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.select.MusicSelector;

/** Resolves the settings belonging to the selected or played chart. */
final class PlayConfigPropertyResolver {
    private PlayConfigPropertyResolver() {}

    static PlayConfig getForHispeed(MainState state) {
        if (state instanceof MusicSelector || state instanceof BMSPlayer) {
            return get(state);
        }
        var song = state.resource.getSongdata();
        return song != null ? state.resource.getPlayerConfig().getPlayConfig(song.getMode()).getPlayconfig() : null;
    }

    static PlayConfig get(MainState state, int side) {
        if (side != 1) return get(state);
        if (state instanceof MusicSelector selector) return selector.getSelectedBarPlayConfig(1);
        if (state instanceof BMSPlayer player) {
            var lane = player.getLanerender(1);
            if (lane != null) return lane.getPlayConfig();
        }
        if (state instanceof AbstractResult) {
            var replay = state.resource.getReplayData();
            if (replay != null && replay.config2P != null) return replay.config2P;
        }
        return get(state);
    }

    static PlayConfig get(MainState state) {
        if (state instanceof MusicSelector selector) {
            return selector.getSelectedBarPlayConfig();
        }
        if (state instanceof BMSPlayer player) {
            var lane = player.getLanerender();
            // Skins load before the lane renderer is initialized.
            return lane != null ? lane.getPlayConfig()
                    : state.resource.getPlayerConfig().getPlayConfig(player.getMode()).getPlayconfig();
        }
        if (state instanceof AbstractResult) {
            var replay = state.resource.getReplayData();
            if (replay != null && replay.config != null) {
                return replay.config;
            }
            var song = state.resource.getSongdata();
            return song != null ? state.resource.getPlayerConfig().getPlayConfig(song.getMode()).getPlayconfig() : null;
        }
        var song = state.resource.getSongdata();
        var config = state.resource.getPlayerConfig();
        return song != null ? config.getPlayConfig(song.getMode()).getPlayconfig()
                : config.getPlayConfig(config.getMode()).getPlayconfig();
    }
}
