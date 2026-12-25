package bms.player.beatoraja.result;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.ir.IRFavorites;
import bms.player.beatoraja.ir.IRFavoriteUpdate;
import bms.player.beatoraja.skin.text.SystemFontFactory;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.*;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import java.util.stream.Collectors;

/** Skin-independent, render-thread-only editor. No network work runs on the rendering thread. */
public final class FavoriteReviewOverlay implements AutoCloseable {
    private static final String[] LABELS = {"音楽", "演奏感", "映像・世界観", "発想", "心に残った", "また遊びたい"};
    private final MainState owner;
    private final String sha256;
    private final int lnmode;
    private final IRFavorites favorites;
    private final Stage stage = new Stage(new ScreenViewport());
    private final BitmapFont font;
    private final Texture pixel;
    private final TextButton[] buttons = new TextButton[6];
    private final Label status;
    private final TextButton refresh;
    /** 確認できたIRがなければ null / null unless the state of at least one IR is known. */
    private IRFavorites.State confirmed;
    /** 全てのIRで選択中のものと、いずれかのIRで選択中のもの / Selected on every IR, and on at least one. */
    private int everywhere, anywhere;
    private boolean busy, closed, closeRequested;

    public FavoriteReviewOverlay(MainState owner, SongData song, int lnmode, IRFavorites favorites, String fontPath) {
        this.owner = owner; this.sha256 = song.getSha256(); this.lnmode = lnmode; this.favorites = favorites;
        var parameter = new FreeTypeFontParameter(); parameter.size = 22;
        font = SystemFontFactory.createFont(Gdx.files.internal(fontPath), parameter);
        Pixmap image = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        image.setColor(Color.WHITE); image.fill(); pixel = new Texture(image); image.dispose();
        var drawable = new TextureRegionDrawable(pixel);
        var style = new TextButton.TextButtonStyle(drawable.tint(new Color(.18f,.18f,.22f,1)),
                drawable.tint(Color.DARK_GRAY), drawable.tint(new Color(.2f,.45f,.3f,1)), font);
        style.fontColor = Color.WHITE; style.disabledFontColor = Color.GRAY;
        var labelStyle = new Label.LabelStyle(font, Color.WHITE);
        var root = new Table(); root.setFillParent(true);
        root.setBackground(drawable.tint(new Color(0,0,0,.94f))); stage.addActor(root);
        root.defaults().pad(7);
        root.add(new Label("ここが好き", labelStyle)).colspan(2).row();
        var title = new Label(song.getTitle() + "  [" + new String[]{"LN", "CN", "HCN"}[lnmode] + "]", labelStyle);
        title.setWrap(true); root.add(title).width(560).colspan(2).row();
        for (int i=0; i<buttons.length; i++) {
            int flag = 1 << i;
            var button = new TextButton(LABELS[i], style);
            button.setProgrammaticChangeEvents(false);
            buttons[i] = button;
            button.addListener(new ChangeListener() { @Override public void changed(ChangeEvent event, Actor actor) {
                if (busy || confirmed == null) return;
                // 一部のIRだけで選択されていれば、残りのIRでも選択して揃える / Selected on some IRs only: select it on the rest.
                boolean selected = (everywhere & flag) == 0;
                everywhere = selected ? everywhere | flag : everywhere & ~flag;
                anywhere = selected ? anywhere | flag : anywhere & ~flag;
                setBusy("送信中…");
                favorites.update(confirmed, new IRFavoriteUpdate(flag, selected)).whenComplete((result, error) ->
                        Gdx.app.postRunnable(() -> complete(result, error)));
            }});
            root.add(button).width(275).height(46); if ((i & 1) == 1) root.row();
        }
        status = new Label("", labelStyle); status.setWrap(true);
        root.add(status).width(560).colspan(2).row();
        refresh = new TextButton("再取得", style);
        refresh.addListener(new ChangeListener() { @Override public void changed(ChangeEvent event, Actor actor) { if (!busy) query(true); }});
        var close = new TextButton("閉じる", style);
        close.addListener(new ChangeListener() { @Override public void changed(ChangeEvent event, Actor actor) { closeRequested = true; }});
        root.add(refresh).width(275).height(46); root.add(close).width(275).height(46);
        if (favorites == null) {
            status.setText("設定画面のIRタブで「ここが好き」の同期を有効にし、対応するIRにログインしてください。");
            refresh.setDisabled(true); updateButtons();
        } else {
            display(favorites.cached(sha256, lnmode));
            query(owner instanceof bms.player.beatoraja.result.MusicResult);
        }
    }

    private void query(boolean force) {
        setBusy("取得中…");
        favorites.query(sha256, lnmode, force).whenComplete((result, error) -> Gdx.app.postRunnable(() -> complete(result, error)));
    }
    private void setBusy(String text) { busy = true; status.setText(text); refresh.setDisabled(true); updateButtons(); }
    private void complete(IRFavorites.State result, Throwable error) {
        if (closed) return;
        busy = false; refresh.setDisabled(false);
        confirmed = error == null && !result.confirmed().isEmpty() ? result : null;
        if (confirmed != null) display(confirmed);
        status.setText(error != null ? "反映を確認できません。再取得して状態を確認してください。\n通信に失敗しました。" : describe(result));
        updateButtons();
    }
    private static String describe(IRFavorites.State state) {
        String failures = state.failures().entrySet().stream().map(failure -> failure.getKey() + ": " + failure.getValue())
                .collect(Collectors.joining("\n"));
        if (state.confirmed().isEmpty()) {
            return failures.isEmpty() ? "ログイン中のIRは「ここが好き」に対応していません。"
                    : "反映を確認できません。再取得して状態を確認してください。\n" + failures;
        }
        String text = "選択すると" + String.join("、", state.confirmed().keySet()) + "に反映されます。再度選択すると解除します。";
        if (state.selectedEverywhere() != state.selectedAnywhere()) text += "\n△は一部のIRだけで選択中です。押すと残りのIRでも選択します。";
        if (!failures.isEmpty()) text += "\n次のIRには反映されません。再取得して状態を確認してください。\n" + failures;
        return text;
    }
    private void display(IRFavorites.State state) {
        everywhere = state.selectedEverywhere(); anywhere = state.selectedAnywhere();
    }
    private void updateButtons() {
        for (int i=0; i<buttons.length; i++) {
            int flag = 1 << i;
            buttons[i].setChecked((everywhere & flag) != 0);
            buttons[i].setText(((everywhere & flag) != 0 ? "● " : (anywhere & flag) != 0 ? "△ " : "○ ") + LABELS[i]);
            buttons[i].setDisabled(busy || confirmed == null);
        }
    }
    public MainState owner() { return owner; }
    public Stage stage() { return stage; }
    public boolean closeRequested() { return closeRequested; }
    public void draw() {
        stage.getViewport().update(Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), true);
        stage.getViewport().apply(); stage.act(Math.min(Gdx.graphics.getDeltaTime(), 1/30f)); stage.draw();
    }
    @Override public void close() { closed = true; stage.dispose(); font.dispose(); pixel.dispose(); }
}
