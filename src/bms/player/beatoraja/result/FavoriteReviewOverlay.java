package bms.player.beatoraja.result;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.ir.IRFavoriteSync;
import bms.player.beatoraja.ir.IRFavoriteUpdate;
import bms.player.beatoraja.ir.IRResponse;
import bms.player.beatoraja.ir.IRReviewState;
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

/** Skin-independent, render-thread-only editor. No network work runs on the rendering thread. */
public final class FavoriteReviewOverlay implements AutoCloseable {
    private static final String[] LABELS = {"音楽", "演奏感", "映像・世界観", "発想", "心に残った", "また遊びたい"};
    private final MainState owner;
    private final String sha256;
    private final int lnmode;
    private final IRFavoriteSync sync;
    private final Stage stage = new Stage(new ScreenViewport());
    private final BitmapFont font;
    private final Texture pixel;
    private final TextButton[] buttons = new TextButton[6];
    private final Label status;
    private final TextButton refresh;
    private IRReviewState confirmed;
    private int displayed;
    private boolean busy, closed, closeRequested;

    public FavoriteReviewOverlay(MainState owner, SongData song, int lnmode, IRFavoriteSync sync, String fontPath) {
        this.owner = owner; this.sha256 = song.getSha256(); this.lnmode = lnmode; this.sync = sync;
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
                boolean selected = (confirmed.favorite() & flag) == 0;
                displayed = selected ? confirmed.favorite() | flag : confirmed.favorite() & ~flag;
                setBusy("送信中…");
                sync.update(sha256, lnmode, new IRFavoriteUpdate(flag, selected)).whenComplete((result, error) ->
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
        if (sync == null) {
            status.setText("Primary IRの「ここが好き」同期を有効にし、対応するIRにログインしてください。");
            refresh.setDisabled(true); updateButtons();
        } else {
            var cached = sync.cached(sha256, lnmode); displayed = cached != null ? cached.favorite() : 0;
            query(owner instanceof bms.player.beatoraja.result.MusicResult);
        }
    }

    private void query(boolean force) {
        setBusy("取得中…");
        sync.query(sha256, lnmode, force).whenComplete((result, error) -> Gdx.app.postRunnable(() -> complete(result, error)));
    }
    private void setBusy(String text) { busy = true; status.setText(text); refresh.setDisabled(true); updateButtons(); }
    private void complete(IRResponse<IRReviewState> result, Throwable error) {
        if (closed) return;
        busy = false; refresh.setDisabled(false);
        if (error == null && result != null && result.isSucceeded() && result.getData() != null) {
            confirmed = result.getData(); displayed = confirmed.favorite(); status.setText("選択するとMochaに反映されます。再度選択すると解除します。");
        } else {
            confirmed = null;
            status.setText("反映を確認できません。再取得して状態を確認してください。\n" +
                    (result != null ? result.getMessage() : "通信に失敗しました。"));
        }
        updateButtons();
    }
    private void updateButtons() {
        for (int i=0; i<buttons.length; i++) {
            buttons[i].setChecked((displayed & (1 << i)) != 0);
            buttons[i].setText(((displayed & (1 << i)) != 0 ? "● " : "○ ") + LABELS[i]);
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
