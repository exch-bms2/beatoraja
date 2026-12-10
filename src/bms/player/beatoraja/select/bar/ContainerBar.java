package bms.player.beatoraja.select.bar;

import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.song.SongData;

import java.util.Arrays;
import java.util.Objects;

/**
 * 指定のバーを子に持つバー
 *
 * @author exch
 */
public class ContainerBar extends DirectoryBar {

	private final String title;
    private final Bar[] childbar;

    public ContainerBar(String title, Bar[] bar) {
        this(null, title, bar);
    }

    /** Retained song bars borrow fresh reviews without replacing their order or display metadata. */
    public ContainerBar(MusicSelector selector, String title, Bar[] bar) {
        super(selector);
        this.title = title;
        childbar = bar;
    }

    @Override
    public String getTitle() {
        return title;
    }

    @Override
    public Bar[] getChildren() {
        if (selector != null) {
            String[] hashes = Arrays.stream(childbar).filter(SongBar.class::isInstance)
                    .map(SongBar.class::cast).map(SongBar::getSongData)
                    .filter(Objects::nonNull)
                    .map(song -> song.getSha256().isEmpty() ? song.getMd5() : song.getSha256())
                    .filter(hash -> !hash.isEmpty()).distinct().toArray(String[]::new);
            if (hashes.length > 0) {
                SongData[] latest = selector.getSongDatabase().getSongDatas(hashes);
                for (Bar child : childbar) if (child instanceof SongBar bar) {
                    SongData song = bar.getSongData();
                    if (song == null) continue;
                    for (SongData updated : latest) {
                        if ((!song.getSha256().isEmpty() && song.getSha256().equals(updated.getSha256()))
                                || (!song.getMd5().isEmpty() && song.getMd5().equals(updated.getMd5()))) {
                            song.setSongReview(updated.getSongReview());
                            break;
                        }
                    }
                }
            }
        }
        return childbar;
    }
}
