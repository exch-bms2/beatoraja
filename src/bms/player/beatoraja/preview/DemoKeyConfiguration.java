package bms.player.beatoraja.preview;

import bms.player.beatoraja.MainController;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.skin.SkinObject.SkinOffset;
import bms.player.beatoraja.skin.property.EventFactory.EventType;
import java.util.List;

/** A display-only editor with private default bindings. Never starts device capture. */
final class DemoKeyConfiguration extends KeyConfiguration implements PreviewDemo {
	private final PreviewContext context;
	private int scenario;
	private static final List<String> SCENES = List.of("7KEY", "14KEY", "24KEY DOUBLE",
			"Waiting", "Controller selection", "Shortcuts", "Disconnected", "Long name");

	DemoKeyConfiguration(MainController main, PreviewContext context) {
		super(main, context.timer(), context.resource());
		this.context = context;
		setScenario(0);
	}

	@Override public List<String> scenarios() { return SCENES; }
	@Override public int scenario() { return scenario; }
	@Override public void setScenario(int index) {
		scenario = index;
		int mode = index == 1 ? 4 : index == 2 ? 6 : 1;
		String name = index == 6 ? "" : index == 7
				? "USB Professional Double Play Arcade Controller (Player 1) - Extended Edition" : "Controller 1";
		previewLayout(mode, index == 3, index == 4, index == 5, name);
	}

	@Override public void create() {}
	@Override public void render() {}
	@Override public void input() {}
	@Override public void executeEvent(int id, int arg1, int arg2) { PreviewGuard.blocks("event " + id); }
	@Override public void executeEvent(EventType e, int arg1, int arg2) { PreviewGuard.blocks("event " + e.name()); }
	@Override protected SkinOffset resolveOffsetValue(int id) { return context.offset(id); }
}
