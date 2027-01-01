package bms.player.beatoraja.select;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import bms.player.beatoraja.select.skin.SkinBar;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.text.SkinText;

/** Which characters the texts of the song list are asked to prepare, and when. */
public final class BarTextPreparationTest {

	public static void main(String[] args) {
		SkinBar bar = new SkinBar(0);
		Text growing = new Text(true, true), otherKind = new Text(true, true), fixed = new Text(true, false), bitmap = new Text(false, false);
		bar.setText(0, growing);
		bar.setText(2, otherKind);
		bar.setText(4, fixed);
		bar.setText(9, bitmap);
		var preparation = new BarTextPreparation();

		preparation.listChanged(bar, () -> Stream.of("abca", "\u66f2\ud83d\ude00", "zz"));
		check(fixed.prepared.equals(List.of("abc\u66f2\ud83d\ude00z")), "a text that cannot grow gets every character of the list once");
		check(growing.prepared.isEmpty() && otherKind.prepared.isEmpty(), "a text that can grow waits until it is shown");
		check(bitmap.prepared.isEmpty(), "a text that needs no preparation gets none");

		check(preparation.isFirstShown(0), "not drawn yet");
		preparation.prepareShown(bar, 0, Stream.of("aab", "b\u66f2"));
		check(!preparation.isFirstShown(0) && preparation.isFirstShown(2), "prepared once until the list changes");
		check(growing.prepared.equals(List.of("ab\u66f2")), "then it gets the characters in view");
		check(otherKind.prepared.isEmpty(), "a kind that is not shown is not prepared");
		for (int kind : new int[] {4, 9, 5}) preparation.prepareShown(bar, kind, Stream.of("new"));
		check(fixed.prepared.size() == 1 && bitmap.prepared.isEmpty(), "complete texts and texts without preparation are left alone");

		preparation.listChanged(bar, () -> Stream.of("x"));
		check(preparation.isFirstShown(0), "a changed list starts over");
		preparation.prepareShown(bar, 0, Stream.of("x"));
		check(growing.prepared.equals(List.of("ab\u66f2", "x")) && fixed.prepared.size() == 2, "a changed list is prepared again");
		System.out.println("BarTextPreparationTest passed");
	}

	private static final class Text extends SkinText {
		private final boolean requires, grows;
		private final List<String> prepared = new ArrayList<>();

		private Text(boolean requires, boolean grows) {
			super(null);
			this.requires = requires;
			this.grows = grows;
		}

		@Override public void prepareFont(String text) { prepared.add(text); }
		@Override public boolean requiresFontPreparation() { return requires; }
		@Override public boolean addsCharactersWhileDrawing() { return grows; }
		@Override protected void prepareText(String text) { }
		@Override public void draw(SkinObjectRenderer sprite, float offsetX, float offsetY) { }
		@Override public void dispose() { }
	}

	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}
}
