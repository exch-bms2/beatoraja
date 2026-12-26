package bms.player.beatoraja.play.skin;

import bms.player.beatoraja.skin.*;
import bms.model.*;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongInformation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Rectangle;

/**
 * ノーツ分布を表示するグラフ
 * 
 * @author exch
 */
public final class SkinNoteDistributionGraph extends SkinObject {

	private MainState state;

	// TODO 各Textureを1枚にまとめてblBindTextureの回数を削減する
	private TextureRegion backtex;
	private TextureRegion shapetex;
	private TextureRegion cursortex;
	
	private Pixmap back = null;
	private Pixmap shape = null;
	private Pixmap cursor = null;

	private BMSModel model;
	private SongData current;
	private int[][] data = new int[0][0];
	private TrackedNote[] trackedNotes = new TrackedNote[0];
	private boolean trackedNotesInitialized;
	private int dirtyStart = -1;
	private int dirtyEnd = -1;

	private static final Color[][] JGRAPH = {
			{ Color.valueOf("44ff44"), Color.valueOf("228822"), Color.valueOf("ff4444"), Color.valueOf("4444ff"), Color.valueOf("222288"), Color.valueOf("cccccc"),
					Color.valueOf("880000") },
			{ Color.valueOf("555555"), Color.valueOf("0088ff"), Color.valueOf("00ff88"), Color.valueOf("ffff00"),
					Color.valueOf("ff8800"), Color.valueOf("ff0000") },
			{ Color.valueOf("555555"), Color.valueOf("44ff44"), Color.valueOf("0088ff"), Color.valueOf("0066cc"),
					Color.valueOf("004488"), Color.valueOf("002244"), Color.valueOf("ff8800"), Color.valueOf("cc6600"),
					Color.valueOf("884400"), Color.valueOf("442200") } };

	private static final Color[][] pmsGraphColor = {
					{ Color.valueOf("44ff44"), Color.valueOf("228822"), Color.valueOf("ff4444"), Color.valueOf("4444ff"), Color.valueOf("222288"), Color.valueOf("cccccc"),
							Color.valueOf("880000") },
					{ Color.valueOf("555555"), Color.valueOf("ff5eb0"), Color.valueOf("ffbe32"), Color.valueOf("dc463c"),
							Color.valueOf("6cc6ff"), Color.valueOf("6cc6ff") },
					{ Color.valueOf("555555"), Color.valueOf("ff5eb0"), Color.valueOf("0088ff"), Color.valueOf("0066cc"),
							Color.valueOf("004488"), Color.valueOf("002244"), Color.valueOf("ff8800"), Color.valueOf("cc6600"),
							Color.valueOf("884400"), Color.valueOf("442200") } };

	private Pixmap[] chips;

	private int max = 20;

	private int type;

	public static final int TYPE_NORMAL = 0;
	public static final int TYPE_JUDGE = 1;
	public static final int TYPE_EARLYLATE = 2;
	
	private static final int[] DATA_LENGTH = {7, 6, 10};

	private boolean isBackTexOff = false;
	private int delay = 500;
	private boolean isOrderReverse = false;
	private boolean isNoGap = false;
	private boolean isNoGapX = false;

	/*
	 * 処理済みノート数 プレイ時は処理済みノート数に変化があった時だけ更新する
	 */
	private int pastNotes = 0;
	private long notesLastUpdateTime;
	private long cursorLastUpdateTime;
	
	/**
	 * 判定を表示するプレイヤー側 0:1P 1:2P(BATTLE の 2P。BATTLE 以外は表示しない)
	 */
	private int player;

	private int starttime;
	private int endtime;
	private float freq;
	private float render;

	private static final Color TRANSPARENT_COLOR = Color.valueOf("00000000");

	private static final class TrackedNote {
		private final Note note;
		private final int second;
		private int state;
		private int playTime;
		private int bucket;

		private TrackedNote(Note note, int second, int bucket) {
			this.note = note;
			this.second = second;
			this.state = note.getState();
			this.playTime = note.getPlayTime();
			this.bucket = bucket;
		}
	}

	public SkinNoteDistributionGraph() {
		this(TYPE_NORMAL, 500, 0, 0, 0, 0);
	}

	public SkinNoteDistributionGraph(int type, int delay, int backTexOff, int orderReverse, int noGap, int noGapX) {
		this(null, type, delay, backTexOff, orderReverse, noGap, noGapX);
	}
	
	public SkinNoteDistributionGraph(Pixmap[] chips, int type, int delay, int backTexOff, int orderReverse, int noGap, int noGapX) {
		this.chips = chips;
		this.type = type;
		this.isBackTexOff = backTexOff == 1;
		this.delay = delay;
		this.isOrderReverse = orderReverse == 1;
		this.isNoGap = noGap == 1;
		this.isNoGapX = noGapX == 1;
		pastNotes = 0;
	}
	
	/**
	 * @param player 0:1P 1:2P
	 */
	public void setPlayer(int player) {
		this.player = player == 1 ? 1 : 0;
	}

	public int getPlayer() {
		return player;
	}

	private static boolean isBattle(MainState state) {
		return state instanceof BMSPlayer play ? play.isBattle() : state instanceof MusicResult result && result.isBattleResult();
	}

	public void prepare(long time, MainState state) {
		if (state instanceof BMSPlayer player && player.getState() == BMSPlayer.STATE_PRACTICE) {
			var property = player.getPracticeConfiguration().getPracticeProperty();
			prepare(time, state, null, property.starttime, property.endtime, property.freq / 100f);
			return;
		}
		prepare(time, state, null, -1, -1, -1);
	}

	public void prepare(long time, MainState state, Rectangle r, int starttime, int endtime, float freq) {
		if (player == 1 && !isBattle(state)) {
			draw = false;
			return;
		}
		super.prepare(time, state);			
		if(r != null) {
			region.set(r);
			draw = true;
		}
		this.state = state;
		this.starttime = starttime;
		this.endtime = endtime;
		this.freq = freq;
		render = time >= delay ? 1.0f : (float) time / delay;
	}

	public void draw(SkinObjectRenderer sprite) {	
		
		final SongData song = state.resource.getSongdata();
		final BMSModel chart = song != null ? song.getBMSModel() : null;
		
		// TODO スキン定義側で分岐できないか？
		if(chips == null) {
			Color[] graphcolor = type != TYPE_NORMAL && chart != null && chart.getMode() == Mode.POPN_9K  ? 
					pmsGraphColor[type] : JGRAPH[type];
			chips = new Pixmap[graphcolor.length];
			for(int i = 0;i < graphcolor.length;i++) {
				chips[i] = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
				chips[i].drawPixel(0, 0, Color.toIntBits(255, (int)(graphcolor[i].b * 255), (int)(graphcolor[i].g * 255), (int)(graphcolor[i].r * 255)));
			}
		}

		// 1秒ごとに描くので、長すぎる譜面では巨大な画像になる。空のグラフにする。 / One column per second: leave overlong charts empty.
		final BMSModel model = chart != null && SongInformation.isAnalyzable(chart) ? chart : null;
		if(shapetex == null || song != current || (this.model == null && model != null)) {
			current = song;
			this.model = model;
			if(type == TYPE_NORMAL && song != null && song.getInformation() != null) {
				updateGraph(song.getInformation().getDistributionValues());				
			} else {
				updateGraph();
			}
		}

		//プレイ時、判定をリアルタイムで更新する
		/*
		 * TODO 高速化のアイデア
		 * BMSPlayerから更新したノーツの時間だけを渡し。指定時間のデータ/イメージのみ更新する
		 * backtex更新は初回のみ
		 */
		if(model != null && state instanceof BMSPlayer) {
			long now = System.currentTimeMillis();
			if(now > notesLastUpdateTime + 750) {
				final int past = player == 1 ? ((BMSPlayer)state).getJudgeManager().getPastNotes(1) : ((BMSPlayer)state).getPastNotes();
				if(type != TYPE_NORMAL && pastNotes != past) {
					pastNotes = past;
					if(updateData()) {
						updateTexture(false, dirtyStart, dirtyEnd + 1);
					}
				}
				notesLastUpdateTime = now;
			}
			if(now > cursorLastUpdateTime + 50) {
				final int oldw = cursor != null ? cursor.getWidth() : 0;
				final int oldh = cursor != null ? cursor.getHeight() : 0;
				final int w = data.length * 5;
				final int h = max * 5;
				cursor.setColor(TRANSPARENT_COLOR);
				cursor.fill();
				// スタートカーソル描画		
				if (starttime >= 0) {
					int dx = (int) (starttime * w / (data.length * 1000));
					cursor.setColor(Color.toIntBits(255, 128, 255, 128));
					cursor.fillRectangle(dx, 0, 3, h);
				}
				// エンドカーソル描画
				if (endtime >= 0) {
					int dx = (int) (endtime * w / (data.length * 1000));
					cursor.setColor(Color.toIntBits(255, 128, 128, 255));
					cursor.fillRectangle(dx, 0, 3, h);
				}
				// 現在カーソル描画
				if (state instanceof BMSPlayer && state.timer.isTimerOn(SkinProperty.TIMER_PLAY)) {
					float currenttime = state.timer.getNowTime(SkinProperty.TIMER_PLAY);
					if (freq > 0) {
						currenttime *= freq;
					}
					int dx = (int) (currenttime * w / (data.length * 1000));
					cursor.setColor(Color.toIntBits(255, 255, 255, 255));
					cursor.fillRectangle(dx, 0, 3, h);
				}
				
				if(cursortex == null) {
					cursortex = new TextureRegion(new Texture(cursor));
				} else if(oldw != w || oldh != h) {
					cursortex.getTexture().dispose();
					cursortex = new TextureRegion(new Texture(cursor));
				} else {
					cursortex.getTexture().draw(cursor, 0, 0);
				}
				cursorLastUpdateTime = now;
			}
			draw(sprite, backtex, region.x, region.y + region.height, region.width, -region.height);
			shapetex.setRegionWidth((int) (shapetex.getTexture().getWidth() * render));
			draw(sprite, shapetex, region.x, region.y + region.height, region.width * render, -region.height);			
			draw(sprite, cursortex, region.x, region.y + region.height, region.width, -region.height);
		} else {
			draw(sprite, backtex, region.x, region.y + region.height, region.width, -region.height);
			shapetex.setRegionWidth((int) (shapetex.getTexture().getWidth() * render));
			draw(sprite, shapetex, region.x, region.y + region.height, region.width * render, -region.height);
		}

	}
	
	public void draw(SkinObjectRenderer sprite, long time, MainState state, Rectangle r, int starttime, int endtime, float freq) {
		prepare(time, state, r, starttime, endtime, freq);
		if(draw) {
			draw(sprite);
		}
	}

	private void updateGraph(int[][] distribution) {
		resetTrackedNotes();
		data = distribution;
		max = 20;
		for(int i = 0;i < distribution.length;i++) {
			int count = 0;
			for(int j = 0;j < distribution[0].length;j++) {
				count += distribution[i][j];
			}
			if (max < count) {
				max = Math.min((count / 10) * 10 + 10, 100);
			}
		}

		updateTexture(true);
	}

	
	private void updateGraph() {
		resetTrackedNotes();
		if (model == null) {
			data = new int[0][DATA_LENGTH[type]];
		} else {
			data = new int[model.getLastTime() / 1000 + 1][DATA_LENGTH[type]];
			
			updateData();
		}
		
		updateTexture(true);
	}
	
	private boolean updateData() {
		if (type != TYPE_NORMAL && trackedNotesInitialized) {
			return updateChangedData();
		}
		int pos = -1;
		int count = 0;
		max = 20;
		for(int[] d : data) {
			Arrays.fill(d, 0);				
		}
		List<TrackedNote> notes = type != TYPE_NORMAL ? new ArrayList<>() : null;

		final Mode mode = model.getMode();
		// BATTLE の判定は、表示する側のレーンだけを数える / In BATTLE, count the judgments of the shown side only
		final boolean oneSide = type != TYPE_NORMAL && mode.player == 2 && isBattle(state);
		final int sideLanes = mode.key / mode.player;
		final int firstLane = oneSide ? player * sideLanes : 0;
		final int lastLane = oneSide ? firstLane + sideLanes : mode.key;
		// #LNMODE is explicitly set to 1 (LN)
		// or #LNMODE is undefined and getLntype (which reflects playconfig) is LN (0)
		final boolean ignoreLNEnd = model.getLnmode() == 1 || (model.getLnmode() == 0 && model.getLntype() == BMSModel.LNTYPE_LONGNOTE);
		for (TimeLine tl : model.getAllTimeLines()) {
			final int index = tl.getTime() / 1000;
			if(index >= data.length) {
				break;
			}
			if (index != pos) {
				if (max < count) {
					max = Math.min((count / 10) * 10 + 10, 100);
				}
				pos = index;
				count = type == TYPE_NORMAL ? data[index][1] + data[index][4] : 0;
			}
			for (int i = firstLane; i < lastLane; i++) {
				Note n = tl.getNote(i);
				if (n != null) {
					final int st = n.getState();
					final int t = n.getPlayTime();
					switch (type) {
					case TYPE_NORMAL:
						if (n instanceof NormalNote) {
							data[index][mode.isScratchKey(i) ? 2 : 5]++;
							count++;
						} else if (n instanceof LongNote) {
							if(!((LongNote)n).isEnd()) {
								for(int lnindex = index;lnindex <= ((LongNote)n).getPair().getTime() / 1000;lnindex++) {
									data[lnindex][mode.isScratchKey(i) ? 1 : 4]++;
								}
								count++;
							}
							if((ignoreLNEnd && ((LongNote) n).isEnd())) {
								data[index][mode.isScratchKey(i) ? 0 : 3]++;
								data[index][mode.isScratchKey(i) ? 1 : 4]--;									
							}
						} else if (n instanceof MineNote) {
							data[index][6]++;
							count++;
						}
						break;
					case TYPE_JUDGE:
						if (n instanceof MineNote || (ignoreLNEnd && n instanceof LongNote && ((LongNote) n).isEnd())) {
							break;
						}
						if (st >= 0 && st < data[index].length) {
							data[index][st]++;
							if (notes != null) {
								notes.add(new TrackedNote(n, index, st));
							}
							count++;
						}
						break;
					case TYPE_EARLYLATE:
						if (n instanceof MineNote || (ignoreLNEnd && n instanceof LongNote && ((LongNote) n).isEnd())) {
							break;
						}
						int bucket = getJudgeBucket(n);
						if (bucket >= 0 && bucket < data[index].length) {
							data[index][bucket]++;
							if (notes != null) {
								notes.add(new TrackedNote(n, index, bucket));
							}
							count++;
						}
						break;
					}							 
				}
			}
		}
		if (max < count) {
			max = Math.min((count / 10) * 10 + 10, 100);
		}
		if (notes != null) {
			trackedNotes = notes.toArray(TrackedNote[]::new);
			trackedNotesInitialized = true;
		} else {
			trackedNotes = new TrackedNote[0];
			trackedNotesInitialized = false;
		}
		dirtyStart = 0;
		dirtyEnd = data.length - 1;
		return true;

	}

	private void resetTrackedNotes() {
		trackedNotes = new TrackedNote[0];
		trackedNotesInitialized = false;
		dirtyStart = -1;
		dirtyEnd = -1;
	}

	private boolean updateChangedData() {
		dirtyStart = data.length;
		dirtyEnd = -1;
		for (TrackedNote tracked : trackedNotes) {
			int state = tracked.note.getState();
			int playTime = tracked.note.getPlayTime();
			if (state == tracked.state && playTime == tracked.playTime) {
				continue;
			}
			int bucket = getJudgeBucket(tracked.note);
			if (tracked.bucket >= 0 && tracked.bucket < data[tracked.second].length) {
				data[tracked.second][tracked.bucket]--;
			}
			if (bucket >= 0 && bucket < data[tracked.second].length) {
				data[tracked.second][bucket]++;
			}
			tracked.state = state;
			tracked.playTime = playTime;
			tracked.bucket = bucket;
			dirtyStart = Math.min(dirtyStart, tracked.second);
			dirtyEnd = Math.max(dirtyEnd, tracked.second);
		}
		return dirtyEnd >= dirtyStart;
	}

	private int getJudgeBucket(Note note) {
		final int st = note.getState();
		if (type == TYPE_JUDGE) {
			return st;
		}
		if (type == TYPE_EARLYLATE) {
			if (st <= 1) {
				return st;
			}
			return note.getPlayTime() >= 0 ? st : st + 4;
		}
		return -1;
	}
	
	private void updateTexture(boolean updateall) {
		updateTexture(updateall, 0, data.length);
	}

	private void updateTexture(boolean updateall, int start, int end) {
		final int oldw = shape != null ? shape.getWidth() : 0;
		final int oldh = shape != null ? shape.getHeight() : 0;
		final int w = data.length * 5;
		final int h = max * 5;
		boolean refresh = false;
		if(shape == null) {
			back = new Pixmap(w, h, Pixmap.Format.RGBA8888);									
			shape = new Pixmap(w, h, Pixmap.Format.RGBA8888);
			cursor = new Pixmap(w, h, Pixmap.Format.RGBA8888);
			refresh = true;
		} else if(oldw != w || oldh != h) {
			back.dispose();				
			shape.dispose();
			cursor.dispose();
			back = new Pixmap(w, h, Pixmap.Format.RGBA8888);									
			shape = new Pixmap(w, h, Pixmap.Format.RGBA8888);						
			cursor = new Pixmap(w, h, Pixmap.Format.RGBA8888);						
			refresh = true;
		} else if(updateall){
			back.setColor(TRANSPARENT_COLOR);
			back.fill();
			shape.setColor(TRANSPARENT_COLOR);
			shape.fill();
			cursor.setColor(TRANSPARENT_COLOR);
			cursor.fill();
			refresh = true;
		}

		start = Math.max(0, start);
		end = Math.min(data.length, end);
		if(updateall) {
			if(!isBackTexOff) {
				back.setColor(0, 0, 0, 0.8f);
				back.fill();

				for (int i = 10; i < max; i += 10) {
					back.setColor(0.007f * i, 0.007f * i, 0, 1.0f);
					back.fillRectangle(0, i * 5, data.length * 5, 50);
				}

				for (int i = 0; i < data.length; i++) {
					// x軸補助線描画
					if (i % 60 == 0) {
						back.setColor(0.25f, 0.25f, 0.25f, 1.0f);
						back.drawLine(i * 5, 0, i * 5, max * 5);
					} else if (i % 10 == 0) {
						back.setColor(0.125f, 0.125f, 0.125f, 1.0f);
						back.drawLine(i * 5, 0, i * 5, max * 5);
					}
				}
			} else if(!refresh){
				for (int i = 0; i < data.length; i++) {
					if(data[i][0] > 0) {
						start = Math.max(0, i - 2);
						end = Math.min(data.length, i + 3);
						break;
					}
				}				
			}
			
			if(backtex == null) {
				backtex = new TextureRegion(new Texture(back));			
			} else if(oldw != w || oldh != h) {
				backtex.getTexture().dispose();
				backtex = new TextureRegion(new Texture(back));
			} else {
				backtex.getTexture().draw(back, 0, 0);
			}
			
		}
		if(!updateall) {
			shape.setColor(TRANSPARENT_COLOR);
			shape.fillRectangle(start * 5, 0, (end - start) * 5, h);
		}

		for (int i = start; i < end; i++) {
			final int[] n = data[i];
			if(!isOrderReverse) {
				for (int j = 0, k = n[0], index = 0; j < max && index < n.length;) {
					if (k > 0) {
						k--;
						shape.drawPixmap(chips[index], 0, 0, 1, 1, i * 5, j * 5, 4 + (isNoGapX ? 1 : 0), 4 + (isNoGap ? 1 : 0));
						j++;
					} else {
						index++;
						if (index == n.length) {
							break;
						}
						k = n[index];
					}
				}
			} else {
				for (int j = 0, k = n[n.length - 1], index = n.length - 1; j < max && index < n.length;) {
					if (k > 0) {
						k--;
						shape.drawPixmap(chips[index], 0, 0, 1, 1, i * 5, j * 5, 4 + (isNoGapX ? 1 : 0), 4 + (isNoGap ? 1 : 0));
						j++;
					} else {
						index--;
						if (index < 0) {
							break;
						}
						k = n[index];
					}
				}
			}
		}
		
		if(shapetex == null) {
			shapetex = new TextureRegion(new Texture(shape));
		} else if(oldw != w || oldh != h) {
			shapetex.getTexture().dispose();
			shapetex = new TextureRegion(new Texture(shape));
		} else {
			shapetex.getTexture().draw(shape, 0, 0);
		}
	}

	@Override
	public void dispose() {
		Optional.ofNullable(backtex).ifPresent(t -> t.getTexture().dispose());
		backtex = null;
		Optional.ofNullable(shapetex).ifPresent(t -> t.getTexture().dispose());
		shapetex = null;
		Optional.ofNullable(cursortex).ifPresent(t -> t.getTexture().dispose());
		cursortex = null;
		Optional.ofNullable(back).ifPresent(Pixmap::dispose);
		back = null;
		Optional.ofNullable(shape).ifPresent(Pixmap::dispose);
		shape = null;
		Optional.ofNullable(cursor).ifPresent(Pixmap::dispose);
		cursor = null;
		Optional.ofNullable(chips).ifPresent(t -> Stream.of(t).forEach(Pixmap::dispose));
		chips = null;
		trackedNotes = new TrackedNote[0];
		trackedNotesInitialized = false;
		setDisposed();
	}

}
