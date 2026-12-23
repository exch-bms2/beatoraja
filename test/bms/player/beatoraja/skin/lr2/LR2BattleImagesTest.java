package bms.player.beatoraja.skin.lr2;

import bms.player.beatoraja.play.skin.LR2PlaySkinLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import bms.player.beatoraja.*;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.skin.PlaySkin;
import bms.player.beatoraja.play.skin.SkinJudge;
import bms.player.beatoraja.play.skin.SkinNote;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.util.Resolution;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.*;

/** Regression for SelfEvolution's side-by-side SRC/DST order and trailing path quotes. */
public final class LR2BattleImagesTest {
    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory("lr2-battle-path-");
        var image = Files.createFile(directory.resolve("judge.png"));
        try {
            var path = "LR2files\\Theme\\judge.png\"";
            var map = new ObjectMap<String, String>();
            check(LR2SkinLoader.getPath(directory.toString(), path, map).toPath().equals(image), "unbalanced quote");
            check(LR2SkinLoader.getPath(directory.toString(), "\"LR2files\\Theme\\*.png\"", map).toPath().equals(image), "quoted wildcard");
        } finally {
            Files.delete(image);
            Files.delete(directory);
        }
        GdxNativesLoader.load();
        var oldFiles = com.badlogic.gdx.Gdx.files;
        com.badlogic.gdx.Gdx.files = new com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files();
        try (var gl = new MockTextureEnvironment()) {
            Texture texture = gl.createTexture();
            var header = new SkinHeader();
            header.setSkinType(SkinType.PLAY_7KEYS_BATTLE);
            header.setSourceResolution(Resolution.HD);
            header.setDestinationResolution(Resolution.HD);
            var loader = new LR2PlaySkinLoader(SkinType.PLAY_7KEYS_BATTLE, Resolution.HD, new Config()) {
                @Override
                protected PlaySkin loadSkin(PlaySkin skin, MainState state, IntIntMap options) {
                    this.skin = skin;
                    imagelist.add(texture);
                    // Each side defines all its images and destinations before the next side starts.
                    for (int side = 0; side < 2; side++) {
                        for (int key = 0; key < 8; key++) {
                            int lane = side * 10 + key;
                            for (String kind : new String[]{"NOTE", "LN_START", "LN_END", "LN_BODY", "MINE"}) {
                                processLine("#SRC_" + kind + "," + lane + ",0,0,0,1,1,1,1,0,0", state);
                            }
                        }
                        for (int key = 0; key < 8; key++) {
                            processLine("#DST_NOTE," + (side * 10 + key) + ",0,10,100,20,10,0,255,255,255,255,0,0,0,0,0,0,0,0,0", state);
                        }
                        processLine("#SRC_NOWJUDGE_" + (side + 1) + "P,5,0,0,0,1,1,1,1,0,0,0", state);
                        processLine("#DST_NOWJUDGE_" + (side + 1) + "P,5,0,10,100,20,10,0,255,255,255,255,0,0,0,0,-1," + (46 + side) + ",0,0,0", state);
                    }
                    return skin;
                }
            };
            PlaySkin skin = loader.loadSkin(null, header, new IntIntMap());
            try {
                SkinNote notes = null;
                int judges = 0;
                for (SkinObject object : skin.getAllSkinObjects()) {
                    if (object instanceof SkinNote n) notes = n;
                    if (object instanceof SkinJudge j) {
                        check(j.getJudge(0) != null && j.getJudge(0).validate(), "judge image and destination");
                        judges++;
                    }
                }
                check(judges == 2 && skin.getJudgeregion() == 2, "both judge regions");
                var lanesField = SkinNote.class.getDeclaredField("lanes");
                lanesField.setAccessible(true);
                Object[] lanes = (Object[]) lanesField.get(notes);
                for (Object lane : lanes) {
                    for (String name : new String[]{"note", "minenote"}) {
                        var sourceField = lane.getClass().getDeclaredField(name);
                        sourceField.setAccessible(true);
                        SkinSource source = (SkinSource) sourceField.get(lane);
                        check(source.getImage(0, null).getTexture() == texture, "source retained on both sides: " + name);
                    }
                    var lnField = lane.getClass().getDeclaredField("longnote");
                    lnField.setAccessible(true);
                    for (SkinSource source : (SkinSource[]) lnField.get(lane)) {
                        check(source.getImage(0, null).getTexture() == texture, "LN/HCN fallback retained on both sides");
                    }
                }
            } finally {
                skin.dispose();
                texture.dispose();
            }
        }
        finally { com.badlogic.gdx.Gdx.files = oldFiles; }
        System.out.println("LR2BattleImagesTest passed");
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
