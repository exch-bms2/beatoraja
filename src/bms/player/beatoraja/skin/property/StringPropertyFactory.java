package bms.player.beatoraja.skin.property;

/** スキンの文字列を ID か名前から引く */
public final class StringPropertyFactory {
	private StringPropertyFactory() {}

	/** 文字列。対応するものがなければ null */
	public static StringProperty getStringProperty(int id) {
		return PropertyDefinitions.INSTALLED.getStringProperty(id);
	}

	public static StringProperty getStringProperty(String name) {
		return PropertyDefinitions.INSTALLED.getStringProperty(name);
	}

	/** 文字列を書き換えるもの。書き換えられなければ null */
	public static StringWriter getStringWriter(int id) {
		return PropertyDefinitions.INSTALLED.getStringWriter(id);
	}

	public static StringWriter getStringWriter(String name) {
		return PropertyDefinitions.INSTALLED.getStringWriter(name);
	}
}
