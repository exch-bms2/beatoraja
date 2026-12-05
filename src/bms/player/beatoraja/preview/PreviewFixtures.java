package bms.player.beatoraja.preview;

import bms.player.beatoraja.song.SongData;

/**
 * スキンプレビューで表示する固定のデータ。ユーザーの曲・スコアのデータベースは読まない。
 */
public final class PreviewFixtures {

	private PreviewFixtures() {
	}

	public static SongData song() {
		final SongData song = new SongData();
		song.setTitle("Skin Preview");
		song.setSubtitle("[ANOTHER]");
		song.setArtist("beatoraja");
		song.setSubartist("preview chart");
		song.setGenre("PREVIEW");
		song.setMode(7);
		song.setDifficulty(4);
		song.setLevel(12);
		song.setMinbpm(150);
		song.setMaxbpm(150);
		song.setNotes(1500);
		song.setLength(120000);
		song.setJudge(100);
		song.setSha256("0".repeat(64));
		return song;
	}
}
