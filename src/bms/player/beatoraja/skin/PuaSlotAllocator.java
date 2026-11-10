package bms.player.beatoraja.skin;

import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.badlogic.gdx.graphics.g2d.BitmapFont;

/**
 * 補助平面文字(U+10000 以上)を BMP の私用領域(PUA: U+E000..U+F8FF、6,400 枠)へ一時的に割り当てる。
 * 元フォントが持つ PUA アイコンや、文字列にそのまま含まれる PUA 文字の枠は予約して上書きしない。
 * Temporarily maps supplementary-plane characters (U+10000+) to BMP Private Use Area slots (U+E000..U+F8FF, 6,400 slots).
 * Slots used by PUA icons in the original font or by literal PUA characters in the text are reserved and never overwritten.
 */
public final class PuaSlotAllocator {

    public static final char PUA_START = 0xe000;
    public static final char PUA_END = 0xf8ff;
    public static final int TOTAL_SLOTS = PUA_END - PUA_START + 1; // 6400

    /**
     * 割り当て済みの枠が解放・横取りされたときに呼ばれる。 / Called when a mapped slot is released or taken over.
     */
    @FunctionalInterface
    public interface EvictionListener {
        void onEvicted(char slot, int evictedCodePoint);
    }

    private final BitSet reservedSlots = new BitSet(TOTAL_SLOTS);
    private final Map<Integer, Character> codePointToSlot = new HashMap<>();
    /** アクセス順(LRU)を保つ逆引き表。 / Reverse map kept in access (LRU) order. */
    private final LinkedHashMap<Character, Integer> slotToCodePoint = new LinkedHashMap<>(16, 0.75f, true);

    public PuaSlotAllocator() {
    }

    /**
     * 枠を予約する。既に動的に割り当て済みなら、その割り当てを外してから予約する。
     * Reserves a slot, dropping any dynamic mapping it currently holds.
     */
    private void reserveSlot(char slot, EvictionListener listener) {
        if (slot >= PUA_START && slot <= PUA_END) {
            reservedSlots.set(slot - PUA_START);
            Integer previous = slotToCodePoint.remove(slot);
            if (previous != null) {
                codePointToSlot.remove(previous);
                if (listener != null) {
                    listener.onEvicted(slot, previous);
                }
            }
        }
    }

    /**
     * 枠が元フォントまたは文字列中の PUA 文字のために予約されているか。
     * Whether a slot is reserved for the original font or for a literal PUA character.
     */
    boolean isReserved(char slot) {
        if (slot >= PUA_START && slot <= PUA_END) {
            return reservedSlots.get(slot - PUA_START);
        }
        return false;
    }

    /**
     * 元の BitmapFontData が持つ PUA グリフ(リズムゲーム用アイコンなど)をすべて予約する。
     * Reserves every PUA glyph already present in the original BitmapFontData (e.g. rhythm-game icons).
     */
    void reserveNativeGlyphs(BitmapFont.BitmapFontData data) {
        if (data == null) {
            return;
        }
        for (int c = PUA_START; c <= PUA_END; c++) {
            if (data.getGlyph((char) c) != null) {
                reserveSlot((char) c, null);
            }
        }
    }

    /**
     * 文字列にそのまま含まれる BMP の PUA 文字を予約し、動的割り当てで上書きされないようにする。
     * Reserves literal BMP PUA characters in the text so dynamic mappings never overwrite them.
     */
    void reserveLiteralPua(String text, EvictionListener listener) {
        if (text == null) {
            return;
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp >= PUA_START && cp <= PUA_END) {
                reserveSlot((char) cp, listener);
            }
            i += Character.charCount(cp);
        }
    }

    /**
     * 割り当て済みの枠を返し、LRU 順を更新する。未割り当てなら null。
     * Returns the mapped slot and refreshes its LRU position; null when unmapped.
     */
    Character getMappedSlot(int codePoint) {
        Character slot = codePointToSlot.get(codePoint);
        if (slot != null) {
            slotToCodePoint.get(slot); // LRU 順の更新 / refresh LRU order
            return slot;
        }
        return null;
    }

    /**
     * 補助平面文字に予約外の枠を割り当てる。空きがなければ requiredCodePoints に含まれない最も古い枠を横取りする。
     * Allocates an unreserved slot for a supplementary code point. When none is free, the least recently used
     * slot whose code point is not in requiredCodePoints is taken over.
     *
     * @param supplementaryCodePoint 割り当てる補助平面文字 / supplementary code point to map
     * @param requiredCodePoints 現在の描画に必要で横取りしてはいけない文字 / code points needed now that must not be evicted
     * @param listener 横取り時に呼ばれる(null 可) / called on eviction (nullable)
     * @return 割り当てた枠。割り当てできなければ null / the slot, or null when nothing can be allocated
     */
    Character allocateSlot(int supplementaryCodePoint, Set<Integer> requiredCodePoints, EvictionListener listener) {
        if (supplementaryCodePoint <= Character.MAX_VALUE) {
            return null;
        }
        Character existing = codePointToSlot.get(supplementaryCodePoint);
        if (existing != null) {
            slotToCodePoint.get(existing); // LRU 順の更新 / refresh LRU order
            return existing;
        }

        // 1. 予約されておらず未使用の枠を先頭から探す / Linear scan for a free, unreserved slot
        for (int c = PUA_START; c <= PUA_END; c++) {
            char candidate = (char) c;
            if (isReserved(candidate)) {
                continue;
            }
            if (!slotToCodePoint.containsKey(candidate)) {
                codePointToSlot.put(supplementaryCodePoint, candidate);
                slotToCodePoint.put(candidate, supplementaryCodePoint);
                return candidate;
            }
        }

        // 2. 空きがなければ、必要でない最も古い枠を横取りする / Otherwise evict the least recently used unneeded slot
        for (Map.Entry<Character, Integer> entry : slotToCodePoint.entrySet()) {
            char candidate = entry.getKey();
            if (isReserved(candidate)) {
                continue;
            }
            int mappedCp = entry.getValue();
            if (requiredCodePoints == null || !requiredCodePoints.contains(mappedCp)) {
                if (listener != null) {
                    listener.onEvicted(candidate, mappedCp);
                }
                codePointToSlot.remove(mappedCp);
                slotToCodePoint.remove(candidate);
                codePointToSlot.put(supplementaryCodePoint, candidate);
                slotToCodePoint.put(candidate, supplementaryCodePoint);
                return candidate;
            }
        }

        return null; // すべての枠が予約済みか使用中 / every slot is reserved or in use
    }

    /**
     * 補助平面文字に割り当てた枠を解放する(グリフ生成に失敗したときの巻き戻し)。
     * Releases the slot mapped to a supplementary code point (rollback after glyph generation failure).
     */
    void releaseSlot(int supplementaryCodePoint) {
        Character slot = codePointToSlot.remove(supplementaryCodePoint);
        if (slot != null) {
            slotToCodePoint.remove(slot);
        }
    }

    /**
     * 動的な割り当てだけを消す。予約は残す。 / Clears dynamic mappings only; reservations are kept.
     */
    void clearMappings() {
        codePointToSlot.clear();
        slotToCodePoint.clear();
    }

    /**
     * 動的な割り当てと予約の両方を消す。 / Clears both dynamic mappings and reservations.
     */
    public void reset() {
        clearMappings();
        reservedSlots.clear();
    }
}
