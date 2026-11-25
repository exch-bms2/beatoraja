package bms.player.beatoraja.download;

/**
 * ダウンローダーの要求が失敗したことを表す。
 * <p>
 * ダウンローダーが返した JSON-RPC のエラーはその {@code code} を、本体側で判定した失敗は負の大きな値を持つ。
 * </p>
 */
public final class DownloaderException extends Exception {

	private static final long serialVersionUID = 1L;

	public static final int NOT_FOUND = -32001;
	public static final int POLICY = -32002;
	public static final int NETWORK = -32003;
	public static final int PLACEMENT = -32004;
	public static final int CANCELLED = -32800;

	/** ダウンローダーが異常終了した、またはプロトコル違反があった（本体側で付与） */
	public static final int HOST_CRASHED = -1_000_001;
	/** 返されたファイルを本体が検証して拒否した（本体側で付与） */
	public static final int HOST_REJECTED = -1_000_002;
	/** ダウンローダーを利用できない（本体側で付与） */
	public static final int HOST_UNAVAILABLE = -1_000_003;

	public final int code;
	/** ダウンローダーが {@code error.data.fallbackUrl} で示したURL。なければ null */
	public final String fallbackUrl;

	public DownloaderException(int code, String message, String fallbackUrl) {
		super(message);
		this.code = code;
		this.fallbackUrl = fallbackUrl;
	}

	public DownloaderException(int code, String message) {
		this(code, message, null);
	}
}
