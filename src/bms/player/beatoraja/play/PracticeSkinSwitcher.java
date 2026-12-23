package bms.player.beatoraja.play;

import java.util.ArrayList;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.logging.Logger;

import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.play.skin.PlaySkin;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinCatalog;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinType;

/**
 * プラクティス中に、プレイを始めずにスキンやその設定を差し替える。替えられたときだけ、プレイヤー設定に残す。
 *
 * Replaces the skin or its settings during practice. The player's settings change only when that succeeds.
 */
final class PracticeSkinSwitcher {

	private PracticeSkinSwitcher() {
	}

	/**
	 * @param previous 今のスキン / the current skin
	 * @param target   替えるスキン。null なら今のスキンの設定だけを替える / the skin to use, or null to change only the settings
	 * @param draft    試す設定。別のスキンへ替えるときは、そのスキンの前回の設定を使う / settings to try; another skin uses its own last ones
	 * @param install  読んだスキンを画面に入れる。入れられなければ、破棄して false を返す / puts the skin on screen, or disposes it and returns false
	 * @return 替えられたか。false なら設定も元のまま / whether it was replaced; if not, the settings are unchanged too
	 */
	static boolean replace(PlaySkin previous, SkinType type, PlayerConfig profile, PlaySide side, SkinHeader target,
			SkinConfig.Property draft, BiFunction<SkinType, SkinConfig, Skin> loader, Predicate<PlaySkin> install) {
		var saved = previous.getEditableNoteProperties();
		if (type == null) return false;
		var configured = profile.getSkinConfig(type, side);
		if (configured == null || configured.getProperties() != saved) return false;
		if (target != null && (!SkinCatalog.supports(target, type) || target.getPath() == null)) return false;
		String path = target == null ? configured.getPath() : target.getPath().toString();
		boolean switching = !SkinCatalog.samePath(path, configured.getPath());
		if (switching) {
			var settings = lastProperties(profile, side, path);
			draft = settings.candidateFor(settings.getPendingSelection());
		}
		var candidateConfig = new SkinConfig(path);
		candidateConfig.setProperties(draft);
		var loaded = loader.apply(type, candidateConfig);
		if (!(loaded instanceof PlaySkin candidate) || (switching && !SkinCatalog.supports(candidate.header, type))) {
			if (loaded != null) loaded.dispose();
			Logger.getGlobal().warning("Practice skin preview could not load: " + path);
			return false;
		}
		if (!install.test(candidate)) return false;

		if (switching) {
			var selected = new SkinConfig(path);
			selected.setProperties(draft.candidateFor(null));
			remember(profile, side, configured, selected);
			profile.setSkinConfig(type, side, selected);
			candidate.setEditableNoteProperties(selected.getProperties());
			return true;
		}
		saved.setOption(draft.getOption());
		saved.setFile(draft.getFile());
		saved.setOffset(draft.getOffset());
		saved.setNumber(draft.getNumber());
		saved.setPendingSelection(null);
		candidate.setEditableNoteProperties(saved);
		return true;
	}

	private static SkinConfig.Property lastProperties(PlayerConfig profile, PlaySide side, String path) {
		var history = profile.getSkinHistory(side);
		if (history != null) {
			for (var skin : history)
				if (skin != null && skin.getProperties() != null && SkinCatalog.samePath(skin.getPath(), path))
					return skin.getProperties();
		}
		return new SkinConfig.Property();
	}

	private static void remember(PlayerConfig profile, PlaySide side, SkinConfig previous, SkinConfig selected) {
		var history = new ArrayList<SkinConfig>();
		history.add(selected);
		history.add(previous);
		if (profile.getSkinHistory(side) != null) {
			for (var item : profile.getSkinHistory(side))
				if (item != null && !SkinCatalog.samePath(item.getPath(), previous.getPath())
						&& !SkinCatalog.samePath(item.getPath(), selected.getPath())) history.add(item);
		}
		profile.setSkinHistory(side, history.toArray(SkinConfig[]::new));
	}
}
