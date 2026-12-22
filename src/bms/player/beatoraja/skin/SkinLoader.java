package bms.player.beatoraja.skin;

import bms.player.beatoraja.*;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;
import bms.player.beatoraja.skin.lr2.LR2SkinHeaderLoader;
import bms.player.beatoraja.skin.lua.LuaSkinLoader;
import bms.player.beatoraja.play.SkinNote;
import bms.player.beatoraja.play.SkinOffsetSettings;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;

import java.io.File;
import java.nio.file.*;
import java.util.Locale;

/**
 * スキンローダー
 *
 * @author exch
 */
public abstract class SkinLoader {
    /**
     * スキンイメージのリソースプール
     */
    private static PixmapResourcePool resource;
    private static final ThreadLocal<PixmapResourcePool> previewResources = new ThreadLocal<>();

    public static void initPixmapResourcePool(int gen) {
    	if(resource != null) {
            SkinTextureCache.disposeIdle();
    		resource.dispose();
    	}
    	resource = new PixmapResourcePool(gen);
    }
    
    /**
     * スキンデータを読み込む
     *
     * @param state
     * @param skinType スキンタイプ
     * @return
     */
    public static Skin load(MainState state, SkinType skinType) {
        var side = state instanceof bms.player.beatoraja.play.BMSPlayer ? state.resource.getPlaySide() : PlaySide.P1;
        SkinConfig skinConfig = state.resource.getPlayerConfig().getSkinConfig(skinType, side);
        Skin skin = null;
        if (skinConfig != null && skinConfig.validate()) {
            var mode = state.resource.getPlayMode();
            if (state instanceof bms.player.beatoraja.play.BMSPlayer && mode != null
                    && (mode.mode == bms.player.beatoraja.BMSPlayerMode.Mode.PRACTICE
                        || mode.mode == bms.player.beatoraja.BMSPlayerMode.Mode.AUTOPLAY)
                    && skinConfig.getProperties().getPendingSelection() != null) {
                skin = loadPending(skinConfig, candidate -> load(state, skinType, candidate));
                PlayerConfig.write(state.resource.getConfig().getPlayerpath(), state.resource.getPlayerConfig());
            }
            if (skin == null) skin = load(state, skinType, skinConfig);
        }
        if (skin instanceof bms.player.beatoraja.play.PlaySkin playSkin) {
            var properties = skinConfig.getProperties();
            if (SkinOffsetSettings.migrateLegacy(playSkin, properties, skinConfig.getPath())) {
                PlayerConfig.write(state.resource.getConfig().getPlayerpath(), state.resource.getPlayerConfig());
            } else if (properties.hasLegacyNoteAdjustment()) {
                java.util.logging.Logger.getGlobal().warning("Legacy note adjustment retained but not applied: "
                        + skinConfig.getPath() + " " + java.util.Arrays.toString(properties.getNoteAdjustment()));
            }
            playSkin.setEditableNoteProperties(properties);
        }
        if(skin == null) {
            SkinConfig.Default defaultSkin = SkinConfig.Default.get(skinType);
            if (defaultSkin != null) {
                skinConfig = new SkinConfig(defaultSkin.path);
                skin = load(state, skinType, skinConfig);
            }
        }
        if (skin == null && skinType != null && skinType.getBattleFallback() != null) {
            // BATTLE スキンが無ければ、同じレーン配置の通常のプレイスキン(DP)で代用する
            java.util.logging.Logger.getGlobal().info(skinType.getName() + " のスキンが無いため "
                    + skinType.getBattleFallback().getName() + " のスキンを使用します");
            skin = load(state, skinType.getBattleFallback());
        }
        return skin;
    }

    static Skin loadPending(SkinConfig config, java.util.function.Function<SkinConfig, Skin> loader) {
        var property = config.getProperties();
        var pending = property.getPendingSelection();
        if (pending == null) return null;
        var candidate = new SkinConfig(config.getPath());
        var values = property.candidateFor(pending);
        candidate.setProperties(values);
        property.setPendingSelection(null);
        Skin loaded = loader.apply(candidate);
        if (loaded instanceof bms.player.beatoraja.play.PlaySkin) {
            property.setOption(values.getOption());
            property.setFile(values.getFile());
            return loaded;
        }
        if (loaded != null) loaded.dispose();
        java.util.logging.Logger.getGlobal().warning("Keeping previous skin settings after deferred load failed: " + config.getPath());
        return null;
    }

    public static Skin load(MainState state, SkinType skinType, SkinConfig sc) {
        return load(state, skinType, sc, true);
    }

    public static Skin loadPracticePreview(MainState state, SkinType skinType, SkinConfig sc) {
        var previous = previewResources.get();
        var temporary = new PixmapResourcePool();
        previewResources.set(temporary);
        try {
            return load(state, skinType, sc, false);
        } finally {
            if (previous == null) previewResources.remove();
            else previewResources.set(previous);
            temporary.dispose();
        }
    }

    private static Skin load(MainState state, SkinType skinType, SkinConfig sc, boolean ageCache) {
        if (sc == null || !sc.validate()) {
            return null;
        }
        final SkinLoadEvents.Load event = new SkinLoadEvents.Load();
        event.begin();
        final Skin skin = loadUntimed(state, skinType, sc, ageCache);
        event.end();
        if (event.shouldCommit()) {
            event.skinType = String.valueOf(skinType);
            event.path = sc.getPath();
            String p = sc.getPath().toLowerCase(Locale.ROOT);
            event.format = p.endsWith(".json") ? "json" : p.endsWith(".luaskin") ? "lua" : "lr2";
            event.success = skin != null;
            event.commit();
        }
        return skin;
    }

    private static Skin loadUntimed(MainState state, SkinType skinType, SkinConfig sc, boolean ageCache) {
        final PlayerResource resource = state.resource;
        try {
            Skin skin;
            String lowerPath = sc.getPath().toLowerCase(Locale.ROOT);
            if (lowerPath.endsWith(".json")) {
                JSONSkinLoader sl = new JSONSkinLoader(state, resource.getConfig());
                skin = sl.loadSkin(Paths.get(sc.getPath()), skinType, sc.getProperties());
            } else if (lowerPath.endsWith(".luaskin")) {
                LuaSkinLoader loader = new LuaSkinLoader(state, resource.getConfig());
                skin = loader.loadSkin(Paths.get(sc.getPath()), skinType, sc.getProperties());
            } else {
                LR2SkinHeaderLoader loader = new LR2SkinHeaderLoader(resource.getConfig());
                SkinHeader header = loader.loadSkin(Paths.get(sc.getPath()), state, sc.getProperties());
                LR2SkinCSVLoader<?> dloader = LR2SkinCSVLoader.getSkinLoader(skinType,  header.getResolution(), resource.getConfig());
                header.setSourceResolution(dloader.src);
                header.setDestinationResolution(dloader.dst);
                skin = dloader.loadSkin(state, header, loader.getOption());
            }
            applyNotesOffsetCenter(skin, sc.getProperties());
            if (ageCache) {
                var phase = SkinLoadEvents.begin("dispose-old");
                SkinLoader.resource.disposeOld();
                SkinTextureCache.INSTANCE.trim();
                BitmapFontCache.ageIdle();
                SkinLoadEvents.end(phase, null);
            }
            return skin;
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    static void applyNotesOffsetCenter(Skin skin, SkinConfig.Property property) {
        if (skin != null && property.getNotesOffsetCenter() != 0) {
            for (SkinObject object : skin.getAllSkinObjects()) {
                if (object instanceof SkinNote) {
                    object.setOffsetCenter(property.getNotesOffsetCenter());
                }
            }
        }
    }

    public static PixmapResourcePool getResource() {
    	if(resource == null) {
    		initPixmapResourcePool(1);
    	}
        return resource;
    }

    public static File getPath(String imagepath, ObjectMap<String, String> filemap) {
        File imagefile = new File(imagepath);
        for (String key : filemap.keys()) {
            if (imagepath.startsWith(key)) {
                String foot = imagepath.substring(key.length());
                String filename = filemap.get(key);
                int wildcard = key.lastIndexOf('*');
                int basename = key.lastIndexOf('/', wildcard < 0 ? key.length() - 1 : wildcard) + 1;
                // The UI stores full filenames; retain the old prefix for legacy suffix-only values.
                int prefixEnd = wildcard < 0 || filename.regionMatches(true, 0, key, basename, wildcard - basename)
                        ? basename : wildcard;
                imagefile = new File(key.substring(0, prefixEnd) + filename + foot);
                // System.out.println(imagefile.getPath());
                imagepath = "";
                break;
            }
        }
        if (imagepath.contains("*")) {
            String ext = imagepath.substring(imagepath.lastIndexOf("*") + 1);
            if(imagepath.contains("|")) {
                if(imagepath.length() > imagepath.lastIndexOf('|') + 1) {
                    ext = imagepath.substring(imagepath.lastIndexOf("*") + 1, imagepath.indexOf('|')) + imagepath.substring(imagepath.lastIndexOf('|') + 1);
                } else {
                    ext = imagepath.substring(imagepath.lastIndexOf("*") + 1, imagepath.indexOf('|'));
                }
            }
            File imagedir = new File(imagepath.substring(0, imagepath.lastIndexOf('/')));
            if (imagedir.exists() && imagedir.isDirectory()) {
                Array<File> l = new Array<File>();
                String lowerExt = ext.toLowerCase(Locale.ROOT);
                for (File subfile : imagedir.listFiles()) {
                    if (subfile.getPath().toLowerCase(Locale.ROOT).endsWith(lowerExt)) {
                        l.add(subfile);
                    }
                }
                if (l.size > 0) {
                    imagefile = l.get((int) (Math.random() * l.size));
                }
            }
        }
        return imagefile;
    }

    public static Texture getTexture(String path, boolean usecim) {
        return getTexture(path, usecim, false);
    }

    public static Texture getTexture(String path, boolean usecim, boolean useMipMaps) {
        var decode = SkinLoadEvents.begin("pixmap-load");
        Pixmap pixmap = loadPixmap(capturePixmapLoadContext(usecim), path);
        SkinLoadEvents.end(decode, path, pixmap != null ? (long) pixmap.getWidth() * pixmap.getHeight() * 4 : 0);
        if (pixmap == null) {
            return null;
        }
        try {
            // プレビューの Pixmap は読み込み直後に捨てられるので、残しても使い回せない
            final SkinTextureCache cache = SkinTextureCache.INSTANCE;
            final boolean cacheable = cache.isEnabled() && previewResources.get() == null;
            if (cacheable) {
                var reuse = SkinLoadEvents.begin("texture-reuse");
                Texture kept = cache.reuse(pixmap, useMipMaps);
                if (kept != null) {
                    bms.player.beatoraja.DrawDiagnostics.label(kept, path);
                    SkinLoadEvents.end(reuse, path, (long) pixmap.getWidth() * pixmap.getHeight() * 4);
                    return kept;
                }
            }
            var upload = SkinLoadEvents.begin("texture-upload");
            Texture texture = cacheable ? cache.upload(pixmap, useMipMaps) : new Texture(pixmap, useMipMaps);
            bms.player.beatoraja.DrawDiagnostics.label(texture, path);
            SkinLoadEvents.end(upload, path, (long) pixmap.getWidth() * pixmap.getHeight() * 4);
            return texture;
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    // ワーカースレッドが ThreadLocal を読まずに済むよう、呼び出し元のプールとキャッシュ可否を保持する
    static final class PixmapLoadContext {
        final PixmapResourcePool resource;
        final boolean allowCim;

        PixmapLoadContext(PixmapResourcePool resource, boolean allowCim) {
            this.resource = resource;
            this.allowCim = allowCim;
        }
    }

    static PixmapLoadContext capturePixmapLoadContext(boolean usecim) {
        final PixmapResourcePool temporary = previewResources.get();
        final PixmapResourcePool resource = temporary == null ? SkinLoader.getResource() : temporary;
        return new PixmapLoadContext(resource, temporary == null && usecim);
    }

    // .cim 書き込みは非アトミックなので、並列利用時は呼び出し側で同一パスを重複排除すること
    static Pixmap loadPixmap(PixmapLoadContext context, String path) {
        final PixmapResourcePool resource = context.resource;
        if (resource.exists(path)) {
            var hit = SkinLoadEvents.begin("pixmap-pool-hit");
            Pixmap pooled = resource.getPixmap(path);
            SkinLoadEvents.end(hit, path);
            return pooled;
        }
        try {
            boolean usePixmapCache = context.allowCim && !path.toLowerCase(Locale.ROOT).endsWith(".webp");
            if (!usePixmapCache) {
                var decode = SkinLoadEvents.begin("image-decode");
                Pixmap pixmap = resource.getPixmap(path);
                SkinLoadEvents.end(decode, path);
                return pixmap;
            }
            long modifiedtime = Files.getLastModifiedTime(Paths.get(path)).toMillis() / 1000;
            int dot = path.lastIndexOf('.');
            String prefix = dot >= 0 ? path.substring(0, dot) : path;
            String cim = prefix + "__" + modifiedtime + ".cim";
            if (resource.exists(cim)) {
                return resource.getPixmap(cim);
            }
            if (Files.exists(Paths.get(cim))) {
                var cimRead = SkinLoadEvents.begin("cim-read");
                Pixmap cached = resource.getPixmap(cim);
                SkinLoadEvents.end(cimRead, cim);
                return cached;
            }
            var decode = SkinLoadEvents.begin("image-decode");
            Pixmap pixmap = resource.getPixmap(path);
            SkinLoadEvents.end(decode, path);
            if (pixmap == null) {
                return null;
            }
            Path parent = Paths.get(path).getParent();
            if (parent != null) {
                try (DirectoryStream<Path> paths = Files.newDirectoryStream(parent)) {
                    for (Path p : paths) {
                        final String filename = p.toString();
                        if (filename.startsWith(prefix + "__") && filename.endsWith(".cim")) {
                            Files.deleteIfExists(p);
                            break;
                        }
                    }
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
            var cimWrite = SkinLoadEvents.begin("cim-write");
            PixmapIO.writeCIM(Gdx.files.local(cim), pixmap);
            SkinLoadEvents.end(cimWrite, cim);
            return pixmap;
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }
}
