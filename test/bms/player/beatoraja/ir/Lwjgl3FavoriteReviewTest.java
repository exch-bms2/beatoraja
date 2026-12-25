package bms.player.beatoraja.ir;

import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.result.FavoriteReviewOverlay;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.*;
import com.badlogic.gdx.backends.lwjgl3.*;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Optional desktop regression: fake IR only, no game data, account or network access. */
public final class Lwjgl3FavoriteReviewTest {
    public static void main(String[] args) {
        var config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("beatoraja reaction panel test");
        config.setWindowedMode(800, 600); config.disableAudio(true); config.setForegroundFPS(60);
        new Lwjgl3Application(new ApplicationAdapter() {
            FavoriteReviewOverlay overlay;
            IRFavorites sync;
            int step, frames;
            final AtomicInteger state = new AtomicInteger(32);
            /** Also has 発想, which the first IR lacks. */
            final AtomicInteger secondState = new AtomicInteger(32 | 8);
            final AtomicInteger writes = new AtomicInteger();
            final AtomicBoolean fail = new AtomicBoolean();
            @Override public void create() {
                try { setup(); } catch (Exception error) { throw new AssertionError(error); }
            }
            private void setup() throws Exception {
                var main = KeyboardQueueTestSupport.allocate(MainController.class);
                KeyboardQueueTestSupport.set(main, MainController.class, "timer", new TimerManager());
                var owner = new MainState(main, MainStateType.MUSICSELECT) {
                    @Override public void create() { }
                    @Override public void render() { }
                };
                var song = new SongData(); song.setSha256("a".repeat(64)); song.setTitle("反応テスト / Reaction test");
                String font = System.getProperty("beatoraja.test.font", "font/VL-Gothic-Regular.ttf");
                try (var offline = new FavoriteReviewOverlay(owner, song, 2, null, font)) {
                    check(buttons(offline.stage().getRoot()).stream().filter(button -> button.getText().toString().startsWith("○")).allMatch(TextButton::isDisabled), "Offline votes disabled");
                }
                var connection = new TestIRConnectionBase() {
                    @Override public IRResponse<IRReviewState> getReview(String sha, int mode) {
                        return fail.get() ? new SimpleIRResponse<>(false, "fixture lookup failure", null)
                                : new SimpleIRResponse<>(true, "", new IRReviewState(sha, mode, state.get()));
                    }
                    @Override public IRResponse<Object> setReview(IRReview review) {
                        check(review.lnmode() == 2 && review.favorite().flag() == 1, "Exact captured target and reaction");
                        writes.incrementAndGet();
                        var change = review.favorite(); state.set(change.selected() ? 33 : 32);
                        return new SimpleIRResponse<>(true, "", new IRReviewState(review.sha256(), 2, state.get()));
                    }
                };
                var second = new TestIRConnectionBase() {
                    @Override public IRResponse<IRReviewState> getReview(String sha, int mode) {
                        return fail.get() ? new SimpleIRResponse<>(false, "fixture lookup failure", null)
                                : new SimpleIRResponse<>(true, "", new IRReviewState(sha, mode, secondState.get()));
                    }
                    @Override public IRResponse<Object> setReview(IRReview review) {
                        var change = review.favorite();
                        secondState.set(change.selected() ? secondState.get() | change.flag() : secondState.get() & ~change.flag());
                        return new SimpleIRResponse<>(true, "", new IRReviewState(review.sha256(), 2, secondState.get()));
                    }
                };
                var irs = new LinkedHashMap<String, IRFavoriteSync>();
                irs.put("First IR", new IRFavoriteSync(connection, null, "fixture", 0));
                irs.put("Second IR", new IRFavoriteSync(second, null, "fixture", 0));
                sync = new IRFavorites(irs, 5000);
                overlay = new FavoriteReviewOverlay(owner, song, 2, sync, font);
                check(reaction(overlay, "音楽").isDisabled(), "Await initial lookup before enabling votes");
                Gdx.input.setInputProcessor(overlay.stage());
            }
            @Override public void render() {
                if (++frames > 360) throw new AssertionError("Panel test timed out at step " + step);
                Gdx.gl.glClearColor(.1f,.1f,.1f,1); Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT); overlay.draw();
                var music = reaction(overlay, "音楽");
                if (step == 0 && !music.isDisabled()) {
                    check(reaction(overlay, "また遊びたい").isChecked(), "Render fetched server selection");
                    var idea = reaction(overlay, "発想");
                    check(!idea.isChecked() && idea.getText().toString().startsWith("△"), "Selected on one IR only is shown as such");
                    music.getClickListener().clicked(new com.badlogic.gdx.scenes.scene2d.InputEvent(), 5, 5); check(music.isDisabled() && music.isChecked(), "Pending change is visible and cannot be repeated while in flight"); step++;
                } else if (step == 1 && !music.isDisabled()) {
                    check(writes.get() == 1 && (secondState.get() & 1) != 0 && music.isChecked(), "Successful vote is confirmed");
                    String screenshot = System.getProperty("beatoraja.favoriteScreenshot");
                    if (screenshot != null) {
                        Pixmap image = Pixmap.createFromFrameBuffer(0, 0, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
                        PixmapIO.writePNG(Gdx.files.absolute(screenshot), image, -1, true); image.dispose();
                    }
                    music.getClickListener().clicked(new com.badlogic.gdx.scenes.scene2d.InputEvent(), 5, 5); step++;
                } else if (step == 2 && !music.isDisabled()) {
                    check(writes.get() == 2 && (secondState.get() & 1) == 0 && !music.isChecked() && reaction(overlay, "また遊びたい").isChecked(), "Clear only the selected item");
                    fail.set(true); buttons(overlay.stage().getRoot()).stream().filter(button -> button.getText().toString().equals("再取得")).findFirst().orElseThrow().getClickListener().clicked(new com.badlogic.gdx.scenes.scene2d.InputEvent(), 5, 5); step++;
                } else if (step == 3 && !buttons(overlay.stage().getRoot()).stream().filter(button -> button.getText().toString().equals("再取得")).findFirst().orElseThrow().isDisabled()) {
                    check(music.isDisabled() && writes.get() == 2, "Failed fetch leaves display read-only"); Gdx.app.exit(); step++;
                }
            }
            @Override public void dispose() { if (overlay != null) overlay.close(); if (sync != null) sync.close(); }
        }, config);
        System.out.println("Lwjgl3FavoriteReviewTest passed (Japanese panel, fetched state, selection/clear, pending state, offline/failure gating)");
    }
    private static TextButton reaction(FavoriteReviewOverlay overlay, String label) {
        return buttons(overlay.stage().getRoot()).stream().filter(button -> button.getText().toString().endsWith(label)).findFirst().orElseThrow();
    }
    private static List<TextButton> buttons(Group group) {
        List<TextButton> result = new ArrayList<>();
        for (Actor actor : group.getChildren()) {
            if (actor instanceof TextButton button) result.add(button);
            else if (actor instanceof Group child) result.addAll(buttons(child));
        }
        return result;
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
