package bms.player.beatoraja.skin.property;

/** スキンの小数値と割合を ID か名前から引く */
public final class FloatPropertyFactory {
	private FloatPropertyFactory() {}

	/** スライダーとグラフの割合。対応するものがなければ null */
	public static FloatProperty getRateProperty(int id) {
		return PropertyDefinitions.INSTALLED.getRateProperty(id);
	}

	public static FloatProperty getRateProperty(String name) {
		return PropertyDefinitions.INSTALLED.getRateProperty(name);
	}

	/** 割合を書き換えるもの。書き換えられなければ null */
	public static FloatWriter getRateWriter(int id) {
		return PropertyDefinitions.INSTALLED.getRateWriter(id);
	}

	public static FloatWriter getRateWriter(String name) {
		return PropertyDefinitions.INSTALLED.getRateWriter(name);
	}

	/** 小数値。なければ割合から引く。どちらにもなければ null */
	public static FloatProperty getFloatProperty(int id) {
		return PropertyDefinitions.INSTALLED.getFloatProperty(id);
	}

	public static FloatProperty getFloatProperty(String name) {
		return PropertyDefinitions.INSTALLED.getFloatProperty(name);
	}
}
