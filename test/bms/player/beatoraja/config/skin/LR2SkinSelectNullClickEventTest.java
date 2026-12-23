package bms.player.beatoraja.config.skin;

import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.property.EventFactory;

import static bms.player.beatoraja.skin.SkinProperty.BUTTON_SKIN_CUSTOMIZE1;

/**
 * Regression: LR2 skinselect skins (e.g. EndlessCirculation) contain objects without a click event.
 * Counting skin-customize buttons must skip them instead of throwing a NullPointerException.
 */
public final class LR2SkinSelectNullClickEventTest {
    public static void main(String[] args) {
        SkinObject noEvent = new TestObject();
        SkinObject customize3 = new TestObject();
        customize3.setClickevent(EventFactory.getEvent(BUTTON_SKIN_CUSTOMIZE1 + 2));
        check(customize3.getClickevent() != null, "customize event must resolve");
        SkinObject customize1 = new TestObject();
        customize1.setClickevent(EventFactory.getEvent(BUTTON_SKIN_CUSTOMIZE1));

        check(LR2SkinSelectSkinLoader.countCustomPropertyButtons(new SkinObject[0]) == 0, "empty skin");
        check(LR2SkinSelectSkinLoader.countCustomPropertyButtons(new SkinObject[] { noEvent }) == 0,
                "object without click event");
        int count = LR2SkinSelectSkinLoader.countCustomPropertyButtons(
                new SkinObject[] { noEvent, customize3, null, customize1, new TestObject() });
        check(count == 3, "expected 3 custom properties, got " + count);
        System.out.println("LR2SkinSelectNullClickEventTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class TestObject extends SkinObject {
        @Override public void draw(SkinObjectRenderer sprite) { }
        @Override public void dispose() { }
    }
}
