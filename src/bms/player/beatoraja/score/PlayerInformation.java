package bms.player.beatoraja.score;

/**
 * プレイヤーの情報
 * 
 * @author exch
 */
public class PlayerInformation {

	/**
	 * プレイヤーID
	 */
	private String id;
	/**
	 * プレイヤー名
	 */
	private String name;
	/**
	 * 段位
	 */
	private String rank;
	/**
	 * Last score activity revision synchronized from the IR server.
	 */
	private long syncRevision = -1;
	/**
	 * スコアの取得元のIR名。IRから取得したものでなければ空 / Name of the IR the scores came from; empty if none.
	 */
	private String irname = "";
	/** 同じプレイヤーのデータベースが複数あるときだけ持つ識別子。保存しない / Only set to tell copies of one player apart; not stored. */
	private String copyKey;

	/** IR ごとに一意な識別子。プレイヤーIDだけでは他のIRの別人と区別できない / A player ID alone may name someone else on another IR. */
	public String rivalKey() {
		return copyKey != null ? copyKey : rivalKey(irname, id);
	}

	static String rivalKey(String irname, String id) {
		return irname + ":" + id;
	}

	void setCopyKey(String copyKey) {
		this.copyKey = copyKey;
	}

	PlayerInformation withName(String name) {
		var copy = new PlayerInformation();
		copy.id = id;
		copy.name = name;
		copy.rank = rank;
		copy.syncRevision = syncRevision;
		copy.irname = irname;
		copy.copyKey = copyKey;
		return copy;
	}

	public String getIrname() {
		return irname;
	}

	public void setIrname(String irname) {
		this.irname = irname != null ? irname : "";
	}

	public String getId() {
		return id;
	}
	
	public void setId(String id) {
		this.id = id;
	}
	
	public String getName() {
		return name;
	}
	
	public void setName(String name) {
		this.name = name;
	}
	
	public String getRank() {
		return rank;
	}
	
	public void setRank(String rank) {
		this.rank = rank;
	}

	public long getSyncRevision() {
		return syncRevision;
	}

	public void setSyncRevision(long syncRevision) {
		this.syncRevision = syncRevision;
	}
}
