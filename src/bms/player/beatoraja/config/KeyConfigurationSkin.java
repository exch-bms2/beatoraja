package bms.player.beatoraja.config;

import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;

public class KeyConfigurationSkin extends Skin {

    /**
     * LR2 のキーコンフィグスキンか。LR2 にページのない 24KEYS 系のモードは切り替え対象から外す。
     */
    private boolean lr2Layout;

    public KeyConfigurationSkin(SkinHeader header) {
        super(header);
    }

    public boolean isLr2Layout() {
        return lr2Layout;
    }

    public void setLr2Layout(boolean lr2Layout) {
        this.lr2Layout = lr2Layout;
    }

    /**
     * スキン自身がキーコンフィグ画面を描くか。描画オブジェクトがないスキンでは、従来の文字だけの画面を描く。
     */
    public boolean drawsKeyConfiguration() {
        return getAllSkinObjects().length > 0;
    }
}
