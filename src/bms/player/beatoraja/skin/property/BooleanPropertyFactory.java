package bms.player.beatoraja.skin.property;

/** スキンの表示条件(option)を ID か名前から引く */
public final class BooleanPropertyFactory {
	private BooleanPropertyFactory() {}

	/** 負の ID と「!」で始まる名前は否定。対応するものがなければ null */
	public static BooleanProperty getBooleanProperty(int id) {
		return PropertyDefinitions.INSTALLED.getBooleanProperty(id);
	}

	public static BooleanProperty getBooleanProperty(String name) {
		return PropertyDefinitions.INSTALLED.getBooleanProperty(name);
	}
}
