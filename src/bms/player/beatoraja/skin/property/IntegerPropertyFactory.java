package bms.player.beatoraja.skin.property;

/** スキンの数値と画像 index を ID か名前から引く */
public final class IntegerPropertyFactory {
	private IntegerPropertyFactory() {}

	/** 数値。対応するものがなければ null */
	public static IntegerProperty getIntegerProperty(int id) {
		return PropertyDefinitions.INSTALLED.getIntegerProperty(id);
	}

	public static IntegerProperty getIntegerProperty(String name) {
		return PropertyDefinitions.INSTALLED.getIntegerProperty(name);
	}

	/** 画像 index。対応するものがなければ null */
	public static IntegerProperty getImageIndexProperty(int id) {
		return PropertyDefinitions.INSTALLED.getImageIndexProperty(id);
	}

	public static IntegerProperty getImageIndexProperty(String name) {
		return PropertyDefinitions.INSTALLED.getImageIndexProperty(name);
	}
}
