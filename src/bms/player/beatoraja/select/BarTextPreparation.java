package bms.player.beatoraja.select;

import java.util.function.Supplier;
import java.util.stream.Stream;

import com.badlogic.gdx.utils.IntSet;

import bms.player.beatoraja.select.skin.SkinBar;
import bms.player.beatoraja.skin.text.SkinText;

/**
 * 一覧のタイトルを描く前に、その文字を用意する。
 * 文字を後から足せるものは、その種類が画面に出たときに、見えているバーの分だけを用意する。一覧の全曲の文字を全種類に
 * ついて作ると、大きなフォルダーでは選曲画面に入るたびに数百 ms 止まる。
 *
 * Prepares the characters of the song list's titles before they are drawn.
 * Texts that can gain characters later are prepared when their kind is first shown, and only for the bars in view: making
 * the characters of every song in the list for every kind stopped the picture for hundreds of ms on entering song select
 * in a large folder.
 */
final class BarTextPreparation {
	/** Kinds of text that were shown since the list changed */
	private final IntSet shown = new IntSet();

	/** 一覧が変わった。 / The list changed. */
	void listChanged(SkinBar bar, Supplier<Stream<String>> allTitles) {
		shown.clear();
		String characters = null;
		for (int kind = 0; kind < SkinBar.BARTEXT_COUNT; kind++) {
			final SkinText text = bar.getText(kind);
			if (text == null || !text.requiresFontPreparation()) continue;
			if (!text.addsCharactersWhileDrawing()) {
				if (characters == null) characters = characters(allTitles.get());
				text.prepareFont(characters);
			}
			bar.clearTextLayoutCache();
		}
	}

	/** 一覧が変わってから、この種類の文字をまだ描いていないか。 / Whether this kind has not been drawn since the list changed. */
	boolean isFirstShown(int kind) {
		return !shown.contains(kind);
	}

	/** この種類の文字を初めて描く直前に呼ぶ。スクロールで増える文字は、描くときに足される。 / Call before this kind is first drawn. Characters that scroll into view later are added when they are drawn. */
	void prepareShown(SkinBar bar, int kind, Stream<String> titlesInView) {
		shown.add(kind);
		final SkinText text = bar.getText(kind);
		if (text != null && text.requiresFontPreparation() && text.addsCharactersWhileDrawing()) {
			text.prepareFont(characters(titlesInView));
		}
	}

	/** タイトルに出てくる文字を 1 つずつ並べたもの。 / Every character of these titles, once. */
	private static String characters(Stream<String> titles) {
		return titles.flatMapToInt(String::codePoints).distinct()
				.collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
	}
}
