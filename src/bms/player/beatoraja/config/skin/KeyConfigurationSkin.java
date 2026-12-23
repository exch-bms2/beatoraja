package bms.player.beatoraja.config.skin;

import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.property.BooleanProperty;
import bms.player.beatoraja.skin.property.BooleanPropertyFactory;

public class KeyConfigurationSkin extends Skin {

    /**
     * LR2 のキーコンフィグスキンか。LR2 にページのない 24KEYS 系のモードは切り替え対象から外す。
     */
    private boolean lr2Layout;
    private Boolean shortcutEditor;

    public KeyConfigurationSkin(SkinHeader header) {
        super(header);
    }

    public boolean isLr2Layout() {
        return lr2Layout;
    }

    public void setLr2Layout(boolean lr2Layout) {
        this.lr2Layout = lr2Layout;
    }

    /** LR2 と同じく、重なったボタンにはすべてクリックを伝える(RED_BELT の TEST PLAY ボタンなど) */
    @Override
    protected boolean clicksOverlappingObjects() {
        return lr2Layout;
    }

    /**
     * スキン自身がキーコンフィグ画面を描くか。描画オブジェクトがないスキンでは、従来の文字だけの画面を描く。
     */
    public boolean drawsKeyConfiguration() {
        return getAllSkinObjects().length > 0;
    }

    /**
     * スキンがショートカット編集画面も描くか。
     * 「ショートカット編集中」の OPTION ({@link SkinProperty#OPTION_KEYCONFIG_SHORTCUT_EDITOR}) を描画条件に使うオブジェクトがあれば描く。
     */
    public boolean drawsShortcutEditor() {
        if (shortcutEditor == null) {
            BooleanProperty editor = BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_SHORTCUT_EDITOR);
            boolean found = false;
            for (SkinObject object : getAllSkinObjects()) {
                for (BooleanProperty condition : object.getDrawCondition()) {
                    if (condition == editor) found = true;
                }
            }
            shortcutEditor = found;
        }
        return shortcutEditor;
    }
}
