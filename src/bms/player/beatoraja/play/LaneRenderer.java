package bms.player.beatoraja.play;

import java.util.*;
import java.util.logging.Logger;

import bms.player.beatoraja.*;
import bms.player.beatoraja.play.judge.JudgeProperty.JudgeWindow;
import bms.player.beatoraja.play.judge.JudgeProperty.NoteType;
import bms.player.beatoraja.play.skin.SkinNote.SkinLane;

import bms.model.*;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.skin.PlaySkin;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.SkinImage;
import bms.player.beatoraja.skin.text.SystemFontFactory;
import bms.player.beatoraja.util.GlfwWindowSupport;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.*;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.GdxRuntimeException;

import static bms.player.beatoraja.CourseData.CourseDataConstraint.*;
import static bms.player.beatoraja.skin.SkinProperty.*;

/**
 * レーン描画用クラス
 * 
 * @author exch
 */
public class LaneRenderer implements Disposable {
	
	private final int side;
	private float basehispeed;

	private float hispeedmargin = 0.25f;

	private BMSModel model;
	private TimeLine[] timelines;

	private int pos;
	private final NotePositionSmoother notePositionSmoother;
	private long nextNoteRefreshCheck;
	private long noteMonitor;
	private int noteRefreshRate;

	private final BMSPlayer main;

	private BitmapFont font;

	private JudgeAreaOverlay judgearea;

	private final PlayerConfig config;
	private PlayConfig playconfig;

	private int currentduration;
    private final Rectangle visibilityClip = new Rectangle();

	private double basebpm;
	private double nowbpm;
	private double mainbpm;
	private double minbpm;
	private double maxbpm;
	
	//PMSのリズムに合わせたノートの拡大用
	//4分から最大拡大までの時間
	private final float noteExpansionTime = 9;
	//最大拡大から通常サイズに戻るまでの時間
	private final float noteContractionTime = 150;

    public LaneRenderer(BMSPlayer main, BMSModel model) {
        this(main, model, 0);
    }

    LaneRenderer(BMSPlayer main, BMSModel model, int side) {
        this.side = side;

		this.main = main;
		notePositionSmoother = main.main.getConfig().isNotePositionSmoothingEnabled() ? new NotePositionSmoother() : null;
		Pixmap hp = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
		hp.drawPixel(0, 0, Color.toIntBits(255, 255, 255, 255));
		hp.dispose();

		try {


			FreeTypeFontParameter parameter = new FreeTypeFontParameter();
			parameter.size = 18;
			font = SystemFontFactory.createFont(
					Gdx.files.internal(main.main.getConfig().getSystemfontpath()), parameter);

		} catch (GdxRuntimeException e) {
			Logger.getGlobal().severe("Practice Font読み込み失敗");
		}

		this.config = main.resource.getPlayerConfig();
		this.playconfig = side == 1 ? main.battle2PDisplayConfig() : config.getPlayConfig(model.getMode()).getPlayconfig().clone();

		init(model);

		for (CourseData.CourseDataConstraint i : main.resource.getConstraint()) {
			if (i == NO_SPEED) {
				playconfig.setHispeed(1.0f);
				playconfig.setLanecover(0);
				playconfig.setLift(0);
				playconfig.setHidden(0);
				playconfig.setEnableConstant(false);
			}
		}
	}

	public void init(BMSModel model) {
		pos = 0;
		this.model = model;
		List<TimeLine> tls = new ArrayList<TimeLine>();
		double cbpm = model.getBpm();
		double cscr = 1.0;
		double cspd = 1.0;
		for (TimeLine tl : model.getAllTimeLines()) {
			if (cbpm != tl.getBPM() || tl.getMicroStop() > 0 || cscr != tl.getScroll() || cspd != tl.getSpeed() || tl.hasSpeedObj() || tl.getSectionLine()) {
				tls.add(tl);
			} else if (tl.existNote() || tl.existHiddenNote()) {
				tls.add(tl);
			}
			cbpm = tl.getBPM();
			cscr = tl.getScroll();
			cspd = tl.getSpeed();
		}
		this.timelines = tls.toArray(new TimeLine[tls.size()]);
		// Logger.getGlobal().info("省略したTimeLine数:" +
		// (model.getAllTimeLines().length - timelines.length) + " / " +
		// model.getAllTimeLines().length);

		minbpm = model.getMinBPM();
		maxbpm = model.getMaxBPM();
		Map<Double, Integer> m = new HashMap<Double, Integer>();
		for (TimeLine tl : model.getAllTimeLines()) {
			Integer count = m.get(tl.getBPM());
			if (count == null) {
				count = 0;
			}
			m.put(tl.getBPM(), count + tl.getTotalNotes());
		}
		int maxcount = 0;
		for (double bpm : m.keySet()) {
			if (m.get(bpm) > maxcount) {
				maxcount = m.get(bpm);
				mainbpm = bpm;
			}
		}
		basebpm = switch (playconfig.getFixhispeed()) {
			case PlayConfig.FIX_HISPEED_OFF -> basebpm;
			case PlayConfig.FIX_HISPEED_STARTBPM -> model.getBpm();
			case PlayConfig.FIX_HISPEED_MINBPM -> minbpm;
			case PlayConfig.FIX_HISPEED_MAXBPM -> maxbpm;
			case PlayConfig.FIX_HISPEED_MAINBPM -> mainbpm;
			default -> basebpm;
		};

		this.setLanecover(playconfig.getLanecover());
		if (playconfig.getFixhispeed() != PlayConfig.FIX_HISPEED_OFF) {
			basehispeed = playconfig.getHispeed();
		}
		this.hispeedmargin = playconfig.getHispeedMargin();

		if (config.isShowjudgearea()) {
			judgearea = new JudgeAreaOverlay();
		}
		}

	public float getHispeed() {
		return playconfig.getHispeed();
	}

	public int getDuration() {
		return playconfig.getDuration();
	}

	public void setDuration(int gvalue) {
		playconfig.setDuration(gvalue < 1 ? 1 : gvalue);
		setLanecover(playconfig.getLanecover());
	}

	public int getCurrentDuration() {
		return currentduration;
	}

	public float getHispeedmargin() {
		return hispeedmargin;
	}

	public void setHispeedmargin(float hispeedmargin) {
		this.hispeedmargin = hispeedmargin;
	}

	public boolean isEnableLift() {
		return playconfig.isEnablelift();
	}

	public float getLiftRegion() {
		return playconfig.getLift();
	}

	public void setLiftRegion(float liftRegion) {
		playconfig.setLift(liftRegion < 0 ? 0 : (liftRegion > 1 ? 1 : liftRegion));
	}

	public float getLanecover() {
		return playconfig.getLanecover();
	}

	public void resetHispeed(double targetbpm) {
		if (playconfig.getFixhispeed() != PlayConfig.FIX_HISPEED_OFF) {
			playconfig.setHispeed((float) ((2400f / (targetbpm / 100) / playconfig.getDuration()) * (1 - (playconfig.isEnablelanecover() ? playconfig.getLanecover() : 0))));
		}
	}
	
	public void setLanecover(float lanecover) {
		playconfig.setLanecover(lanecover < 0 ? 0 : (lanecover > 1 ? 1 : lanecover));
		resetHispeed(basebpm);
	}

	public void setEnableLanecover(boolean b) {
		playconfig.setEnablelanecover(b);
	}

	public boolean isEnableLanecover() {
		return playconfig.isEnablelanecover();
	}

	public float getHiddenCover() {
		return playconfig.getHidden();
	}

	public void setHiddenCover(float hiddenCover) {
		playconfig.setHidden(hiddenCover < 0 ? 0 : (hiddenCover > 1 ? 1 : hiddenCover));
	}

	public boolean isEnableHidden() {
		return playconfig.isEnablehidden();
	}

	public void changeHispeed(boolean b) {
		float f = 0;
		if (playconfig.getFixhispeed() != PlayConfig.FIX_HISPEED_OFF) {
			f = basehispeed * hispeedmargin * (b ? 1 : -1);
		} else {
			f = hispeedmargin * (b ? 1 : -1);
		}
		if (playconfig.getHispeed() + f > 0 && playconfig.getHispeed() + f < 20) {
			playconfig.setHispeed(playconfig.getHispeed() + f);
		}
	}

	/** Absolute adjustment, independent of the configured key step and fixed-HS multiplier. */
	void addHispeed(float delta) {
		float next = MathUtils.clamp(playconfig.getHispeed() + delta, PlayConfig.HISPEED_MIN, PlayConfig.HISPEED_MAX);
		playconfig.setHispeed(next);
		if (playconfig.getFixhispeed() != PlayConfig.FIX_HISPEED_OFF && basebpm > 0) {
			// BMSPlayer saves the green number for fixed HS, so keep it consistent with the new speed.
			double visible = playconfig.isEnablelanecover() ? 1 - playconfig.getLanecover() : 1;
			int duration = (int) Math.round(240000 * visible / basebpm / next);
			playconfig.setDuration(MathUtils.clamp(duration, PlayConfig.DURATION_MIN, PlayConfig.DURATION_MAX));
		}
	}
	
	public PlayConfig getPlayConfig() {
		return playconfig;
	}

	/**
	 * 前後のSPEED値を現在の拍位置で補間する
	 * 
	 * @param microtime
	 * @param nextTimeline 現在時刻より後にある最初のタイムラインのインデックス
	 * @return speed value
	 */
	private double getCurrentSpeed(long microtime, int nextTimeline) {
		double speed = 1.0;
		TimeLine prev = null;
		TimeLine next = null;
		for (TimeLine tl : timelines) {
			if (!tl.hasSpeedObj()) {
				continue;
			}
			if (tl.getMicroTime() <= microtime) {
				speed = tl.getSpeed();
				prev = tl;
			} else {
				next = tl;
				break;
			}
		}
		if (next == null) {
			return speed;
		}
		if (prev == null) {
			return next.getSpeed();
		}
		final double start = prev.getSection();
		final double end = next.getSection();
		if (end <= start) {
			return next.getSpeed();
		}
		final TimeLine current = timelines[nextTimeline - 1];
		final TimeLine following = timelines[nextTimeline];
		final long scrollStart = current.getMicroTime() + current.getMicroStop();
		double section = current.getSection();
		if (microtime > scrollStart) {
			section += (following.getSection() - section) * (microtime - scrollStart)
					/ (following.getMicroTime() - scrollStart);
		}
		double progress = (section - start) / (end - start);
		progress = Math.max(0, Math.min(1, progress));
		return speed + (next.getSpeed() - speed) * progress;
	}

	public void drawLane(SkinObjectRenderer sprite, long time, SkinLane[] lanes, SkinOffset[] offsets) {
		drawLane(sprite, time, lanes, offsets, 0);
	}

	private long notePositionTimeOffset(long microtime) {
		if (notePositionSmoother == null) return 0;
		if (main.getState() != BMSPlayer.STATE_PLAY || !main.timer.isTimerOn(TIMER_PLAY)
				|| !(Gdx.graphics instanceof Lwjgl3Graphics graphics)) {
			notePositionSmoother.reset();
			nextNoteRefreshCheck = 0;
			return 0;
		}
		final long now = main.timer.getNowMicroTime();
		final long origin = main.timer.getMicroTimer(TIMER_PLAY);
		final Config systemConfig = main.main.getConfig();
		if (!systemConfig.isVsync()) {
			nextNoteRefreshCheck = 0;
			return notePositionSmoother.sampleCapped(microtime, origin, systemConfig.getMaxFramePerSecond(), now);
		}
		if (nextNoteRefreshCheck == 0 || now >= nextNoteRefreshCheck) {
			nextNoteRefreshCheck = now + 250_000;
			// Monitor enumeration allocates in libGDX, and window position is unavailable on Wayland.
			if (GlfwWindowSupport.hasWindowPosition()
					&& graphics.getDisplayMode() instanceof Lwjgl3Graphics.Lwjgl3DisplayMode mode) {
				if (noteMonitor != mode.getMonitor()) notePositionSmoother.reset();
				noteMonitor = mode.getMonitor();
				noteRefreshRate = mode.refreshRate;
			} else {
				noteRefreshRate = 0;
			}
		}
		return notePositionSmoother.sample(microtime, origin, noteRefreshRate);
	}

	public void drawLane(SkinObjectRenderer sprite, long time, SkinLane[] lanes, SkinOffset[] offsets, int offsetcenter) {
        if (main.isBattle() && main.getLanerender(1) != this && main.getLanerender(1) != null) {
            final int half = lanes.length / 2;
            drawLaneSide(sprite, time, lanes, offsets, offsetcenter, 0, half);
            main.getLanerender(1).drawLaneSide(sprite, time, lanes, offsets, offsetcenter, half, lanes.length);
        } else {
            drawLaneSide(sprite, time, lanes, offsets, offsetcenter, 0, lanes.length);
        }
    }

    private void drawLaneSide(SkinObjectRenderer sprite, long time, SkinLane[] lanes, SkinOffset[] offsets,
            int offsetcenter, int firstLane, int laneLimit) {
		final PlaySkin skin = (PlaySkin) main.getSkin();
		final boolean anchored = offsetcenter >= 1 && offsetcenter <= 9;
		float offsetX = 0;
		float offsetY = 0;
		float offsetW = 0;
		float offsetH= 0;
		for(SkinOffset offset : offsets) {
			offsetX += offset.x;
			offsetY += offset.y;
			offsetW += offset.w;
			offsetH += offset.h;
		}
		if (anchored) {
			offsetX -= offsetW * SkinObject.getOffsetCenterX(offsetcenter);
			offsetY -= offsetH * SkinObject.getOffsetCenterY(offsetcenter);
		}
		
		time = (main.timer.isTimerOn(TIMER_PLAY) ? time - main.timer.getTimer(TIMER_PLAY) : 
			(main.timer.isTimerOn(141) ? time - main.timer.getTimer(141) : 0)) + config.getJudgetiming();
		if (main.getState() == BMSPlayer.STATE_PRACTICE) {
			time = main.getPracticeConfiguration().getPracticeProperty().starttime;
			pos = 0;
		}
		final long microtime = time * 1000;
		final boolean showTimeline = (main.getState() == BMSPlayer.STATE_PRACTICE);

		final float hispeed = main.getState() != BMSPlayer.STATE_PRACTICE ? playconfig.getHispeed() : 1.0f;
		final Rectangle[] playerr = skin.getLaneGroupRegion();
		double bpm = model.getBpm();
		double nbpm = bpm;
		double nscroll = 1.0;
		int nextTimeline = pos > 5 ? pos - 5 : 0;
		for (; nextTimeline < timelines.length && timelines[nextTimeline].getMicroTime() <= microtime; nextTimeline++) {
			nbpm = timelines[nextTimeline].getBPM();
			nscroll = timelines[nextTimeline].getScroll();
		}
		nowbpm = nbpm;
		final boolean enableConstant = playconfig.isEnableConstant() && (main.getState() != BMSPlayer.STATE_PRACTICE);
		final double speed = enableConstant? 1.0 : getCurrentSpeed(microtime, nextTimeline);
		final double region = nscroll > 0 ? (240000 / nbpm / hispeed / speed) / nscroll : 0;
		// double sect = (bpm / 60) * 4 * 1000;
		// TODO hu,hlをレーン毎に変更
		final double hu = lanes[firstLane].region.y + lanes[firstLane].region.height;
		final double hl = playconfig.isEnablelift() ? lanes[firstLane].region.y + lanes[firstLane].region.height * playconfig.getLift() : lanes[firstLane].region.y;
		final double rxhs = (hu - hl) * hispeed * speed;
		final long noteTimeOffset = notePositionTimeOffset(microtime);
		double noteYOffset = 0;
		if (noteTimeOffset != 0 && nextTimeline > 0 && nextTimeline < timelines.length) {
			final TimeLine previous = timelines[nextTimeline - 1];
			final TimeLine next = timelines[nextTimeline];
			noteYOffset = NotePositionSmoother.positionOffset(microtime, noteTimeOffset,
					previous.getMicroTime() + previous.getMicroStop(), next.getMicroTime(),
					(next.getSection() - previous.getSection()) * previous.getScroll() * rxhs);
		}
		double y = hl;

		final float lanecover = playconfig.isEnablelanecover() ? playconfig.getLanecover() : 0;
		currentduration = (int) Math.round(region * (1 - lanecover));
		
		if (side == 0) main.getOffsetValue(OFFSET_LIFT).y = (float) (hl - lanes[firstLane].region.y);
		main.getOffsetValue(side == 1 ? OFFSET_LANECOVER_2P : OFFSET_LANECOVER).y = (float) ((hl - hu) * lanecover);
        if (!main.isBattle()) main.getOffsetValue(OFFSET_LANECOVER_2P).y = main.getOffsetValue(OFFSET_LANECOVER).y;
		// TODO HIDDENとLIFT混在の必要性とHIDDENの必要性
		if (side == 0) {
			final SkinOffset hidden = main.getOffsetValue(OFFSET_HIDDEN_COVER);
			if (playconfig.isEnablehidden()) {
				hidden.a = 0;
				if (playconfig.isEnablelift()) {
					hidden.y =  (1 - playconfig.getLift()) * playconfig.getHidden()
							* skin.getLaneRegion()[0].height;
				} else {
					hidden.y = playconfig.getHidden() * skin.getLaneRegion()[0].height;
				}
			} else {
				hidden.a = -255;
			}

		}
		// 判定エリア表示
		if (judgearea != null) {
			judgearea.draw(sprite, microtime, lanes, rxhs, hl, firstLane, laneLimit);
		}

		// draw section line
		final double orgy = y;
		final int baseduration = playconfig.getDuration();
		final float alphaLimit =  playconfig.getConstantFadeinTime() * 1000;
		// CONSTANT中のLN本体を描画する上限時刻。ノート自体の表示判定と同じ境界で、
		// ここを超える分は描かない。CONSTANT無効時は打ち切らない
		final long lnLimit = enableConstant ? microtime + baseduration * 1000L : Long.MAX_VALUE;
		for (int i = pos; i < timelines.length && y <= hu; i++) {
			final TimeLine tl = timelines[i];
			if (tl.getMicroTime() >= microtime) {
				if (enableConstant) {
					final long targetTime = microtime + (baseduration * 1000);
					final long timeDifference = tl.getMicroTime() - targetTime;
					if(alphaLimit >= 0) {
						if (tl.getMicroTime() >= targetTime) {
						    if (timeDifference < alphaLimit) {
						    	// フェードイン処理
						        sprite.setColor(1f, 1f, 1f, (alphaLimit - timeDifference) / alphaLimit);
						    } else {
						    	// ノーツ非表示
						        continue;
						    }
						} else {
						    sprite.setColor(Color.WHITE);
						}
					} else {
						if (tl.getMicroTime() >= targetTime) {
					    	// ノーツ非表示
							continue;
						} else {
						    if (timeDifference > alphaLimit) {
						    	// フェードイン処理
						        sprite.setColor(1f, 1f, 1f, 1f - (alphaLimit - timeDifference) / alphaLimit);
						    } else {
							    sprite.setColor(Color.WHITE);
						    }
						}						
					}
				}

				if (i > 0) {
					final TimeLine prevtl = timelines[i - 1];
					if (prevtl.getMicroTime() + prevtl.getMicroStop() > microtime) {
						y += (tl.getSection() - prevtl.getSection()) * prevtl.getScroll() * rxhs;
					} else {
						y += (tl.getSection() - prevtl.getSection()) * prevtl.getScroll() * (tl.getMicroTime() - microtime)
								/ (tl.getMicroTime() - prevtl.getMicroTime() - prevtl.getMicroStop()) * rxhs;
					}
				} else {
					y += tl.getSection() * (tl.getMicroTime() - microtime) / tl.getMicroTime() * rxhs;
				}
				if (showTimeline && (i > 0 && (tl.getTime() / 1000) > (timelines[i - 1].getTime() / 1000))) {
					for (SkinImage line : skin.getTimeLine()) {
                        if (main.isBattle() && (skin.getTimeLine().length <= side || line != skin.getTimeLine()[side])) continue;
						line.draw(sprite, time, main, 0, (int) (y - hl));
					}
					for (Rectangle r : playerr) {
                        if (main.isBattle() && (playerr.length <= side || r != playerr[side])) continue;
						// TODO 数値もスキンベースへ移行
						if(font != null) {
							sprite.draw(font, String.format("%2d:%02d.%1d", tl.getTime() / 60000,
									(tl.getTime() / 1000) % 60, (tl.getTime() / 100) % 10), r.x + 4, (float) (y + 20), Color.valueOf("40c0c0"));							
						}
					}
				}

				if (config.isBpmguide() || showTimeline) {
					if (tl.getBPM() != nbpm) {
						for (SkinImage line : skin.getBPMLine()) {
                        if (main.isBattle() && (skin.getBPMLine().length <= side || line != skin.getBPMLine()[side])) continue;
							line.draw(sprite, time, main, 0, (int) (y - hl));
						}
						for (Rectangle r : playerr) {
                        if (main.isBattle() && (playerr.length <= side || r != playerr[side])) continue;
							// TODO 数値もスキンベースへ移行
							if(font != null) {
								sprite.draw(font, "BPM" + ((int) tl.getBPM()), r.x + r.width / 2, (float) (y + 20), Color.valueOf("00c000"));
							}
							
						}

					}
					if (tl.getStop() > 0) {
						for (SkinImage line : skin.getStopLine()) {
                        if (main.isBattle() && (skin.getStopLine().length <= side || line != skin.getStopLine()[side])) continue;
							line.draw(sprite, time, main, 0, (int) (y - hl));
						}
						for (Rectangle r : playerr) {
                        if (main.isBattle() && (playerr.length <= side || r != playerr[side])) continue;
							// TODO 数値もスキンベースへ移行
							if(font != null) {
								sprite.draw(font, "STOP " + ((int) tl.getStop()) + "ms", r.x + r.width / 2, (float) (y + 20), Color.valueOf("c0c000"));								
							}
						}
					}

				}
				// 小節線描画
				if (tl.getSectionLine()) {
					for (SkinImage line : skin.getLine()) {
                        if (main.isBattle() && (skin.getLine().length <= side || line != skin.getLine()[side])) continue;
						line.draw(sprite, time, main, 0, (int) (y - hl));
					}
				}
				nbpm = tl.getBPM();
			} else if (pos == i - 1) {
				boolean b = true;
				for (int lane = firstLane; lane < laneLimit; lane++) {
					final Note previous = timelines[pos].getNote(lane);
					if (enableConstant && previous instanceof LongNote ln && !ln.isEnd()
							&& ln.getPair().getMicroTime() >= microtime) {
						b = false;
						break;
					}
					final Note note = tl.getNote(lane);
					if (note != null && ((note instanceof LongNote ln && (ln.isEnd() ? ln : ln.getPair()).getMicroTime() >= microtime)
							|| (config.isShowpastnote() && note instanceof NormalNote && note.getState() == 0))) {
						b = false;
						break;
					}
				}
				if (b) {
					pos = i;
				}
			}
		}

        final NoteVisibility visibility = main.getState() == BMSPlayer.STATE_PRACTICE
                ? NoteVisibility.OFF : NoteVisibility.of(playconfig.getNoteVisibility());
        final boolean visibilityClipped = visibility != NoteVisibility.OFF;
        if (visibilityClipped) {
            // Use this side's visible field, including its own lane-cover amount and shared lift.
            float height = (float)((hu - hl) * (1 - lanecover));
            float bottom = visibility.bottom((float)hl, height);
            // Only this side's notes are drawn in this pass; do not crop horizontal beat/size effects.
            visibilityClip.set(0, bottom, skin.getWidth(), visibility.top((float)hl, height) - bottom);
            if (!sprite.pushClip(visibilityClip.x, visibilityClip.y, visibilityClip.width, visibilityClip.height)) return;
        }
        try {
		sprite.setColor(Color.WHITE);
		sprite.setBlend(0);
		sprite.setType(SkinObjectRenderer.TYPE_NORMAL);
		y = orgy;
		final long now = main.timer.getNowTime();
		
		for (int i = pos; i < timelines.length && y <= hu; i++) {
			final TimeLine tl = timelines[i];
			if (enableConstant) {
				final long targetTime = microtime + (baseduration * 1000);
				final long timeDifference = tl.getMicroTime() - targetTime;
				if(alphaLimit >= 0) {
					if (tl.getMicroTime() >= targetTime) {
					    if (timeDifference < alphaLimit) {
					    	// フェードイン処理
					        sprite.setColor(1f, 1f, 1f, (alphaLimit - timeDifference) / alphaLimit);
					    } else {
					    	// ノーツ非表示
					        continue;
					    }
					} else {
					    sprite.setColor(Color.WHITE);
					}
				} else {
					if (tl.getMicroTime() >= targetTime) {
				    	// ノーツ非表示
						continue;
					} else {
					    if (timeDifference > alphaLimit) {
					    	// フェードイン処理
					        sprite.setColor(1f, 1f, 1f, 1f - (alphaLimit - timeDifference) / alphaLimit);
					    } else {
						    sprite.setColor(Color.WHITE);
					    }
					}						
				}
			}

			if (tl.getMicroTime() >= microtime) {
				if (i > 0) {
					final TimeLine prevtl = timelines[i - 1];
					if (prevtl.getMicroTime() + prevtl.getMicroStop() > microtime) {
						y += (tl.getSection() - prevtl.getSection()) * prevtl.getScroll() * rxhs;
					} else {
						y += (tl.getSection() - prevtl.getSection()) * prevtl.getScroll() * (tl.getMicroTime() - microtime)
								/ (tl.getMicroTime() - prevtl.getMicroTime() - prevtl.getMicroStop()) * rxhs;
					}
				} else {
					y += tl.getSection() * (tl.getMicroTime() - microtime) / tl.getMicroTime() * rxhs;
				}
			}
			// Keep timeline traversal, visibility and lane state on the uncorrected clock.
			final double noteY = tl.getMicroTime() > microtime ? y + noteYOffset : y;
			// ノート描画
			for (int lane = firstLane; lane < laneLimit; lane++) {
				final float scale = lanes[lane].scale;
				final Note note = tl.getNote(lane);
				if (note != null) {
					//4分のタイミングでノートを拡大する
					float dstx = lanes[lane].region.x + offsetX;
					float dsty = (float) noteY + offsetY;
					float dstw = lanes[lane].region.width + offsetW;
					float dsth = scale + offsetH;
					// Explicit anchors affect offsets only; the beat animation remains centered on the resized note.
					final float expansionWidth = lanes[lane].region.width + (anchored ? offsetW : 0);
					final float expansionHeight = scale + (anchored ? offsetH : 0);
					if(skin.getNoteExpansionRate()[0] != 100 || skin.getNoteExpansionRate()[1] != 100) {
						if((now - main.getNowQuarterNoteTime()) < noteExpansionTime) {
							dstw *= 1 + (skin.getNoteExpansionRate()[0]/100.0f - 1) * (now - main.getNowQuarterNoteTime()) / noteExpansionTime;
							dsth *= 1 + (skin.getNoteExpansionRate()[1]/100.0f - 1) * (now - main.getNowQuarterNoteTime()) / noteExpansionTime;
							dstx -= (dstw - expansionWidth) / 2;
							dsty -= (dsth - expansionHeight) / 2;
						} else if((now - main.getNowQuarterNoteTime()) >= noteExpansionTime && (now - main.getNowQuarterNoteTime()) <= (noteExpansionTime + noteContractionTime)) {
							dstw *= 1 + (skin.getNoteExpansionRate()[0]/100.0f - 1) * (noteContractionTime - (now - main.getNowQuarterNoteTime() - noteExpansionTime)) / noteContractionTime;
							dsth *= 1 + (skin.getNoteExpansionRate()[1]/100.0f - 1) * (noteContractionTime - (now - main.getNowQuarterNoteTime() - noteExpansionTime)) / noteContractionTime;
							dstx -= (dstw - expansionWidth) / 2;
							dsty -= (dsth - expansionHeight) / 2;
						}
					}
					if (note instanceof NormalNote) {
						// draw normal note
						if (lanes[lane].dstnote2 != Integer.MIN_VALUE) {
							if (tl.getMicroTime() >= microtime && (note.getState() == 0 || note.getState() >= 4)) {
								final TextureRegion s = config.isMarkprocessednote() && note.getState() != 0
								? lanes[lane].processedImage : lanes[lane].noteImage;
								sprite.draw(s, dstx, dsty, dstw, dsth);
							}
						} else if (tl.getMicroTime() >= microtime || (config.isShowpastnote() && note.getState() == 0)) {
							final TextureRegion s = config.isMarkprocessednote() && note.getState() != 0
									? lanes[lane].processedImage : lanes[lane].noteImage;
							sprite.draw(s, dstx, dsty, dstw, dsth);
						}
					} else if (note instanceof LongNote ln) {
						if (!ln.isEnd() && ln.getPair().getMicroTime() >= microtime) {
							// if (((LongNote) note).getEnd() == null) {
							// Logger.getGlobal().warning(
							// "LN終端がなく、モデルが正常に表示されません。LN開始時間:"
							// + ((LongNote) note)
							// .getStart()
							// .getTime());
							// } else {
							double dy = 0;
							boolean clipped = false;
							TimeLine prevtl = tl;
							for (int j = i + 1; j < timelines.length
									&& prevtl.getSection() != ln.getPair().getSection(); j++) {
								final TimeLine nowtl = timelines[j];
								if (nowtl.getMicroTime() >= microtime) {
									// 区間の全長と、譜面が実際に進む時間。STOP中は進まないので除く
									final double full = (nowtl.getSection() - prevtl.getSection())
											* prevtl.getScroll() * rxhs;
									final long scrollStart = prevtl.getMicroTime() + prevtl.getMicroStop();
									final long span = nowtl.getMicroTime() - scrollStart;
									if (nowtl.getMicroTime() > lnLimit) {
										clipped = true;
										// 表示境界をまたぐ区間は境界までの分だけ伸ばして打ち切る。
										// 以降は描かないので走査もここで止める
										if (span > 0) {
											final long from = Math.max(microtime, scrollStart);
											dy += full * Math.max(0, lnLimit - from) / span;
										}
										break;
									}
									if (scrollStart > microtime) {
										dy += full;
									} else {
										dy += full * (nowtl.getMicroTime() - microtime) / span;
									}
								}
								prevtl = nowtl;
							}
							if (dy > 0 && noteYOffset != 0) {
								// Move the visible end, keeping held starts and CONSTANT's clipping edge fixed.
								dy += (clipped || ln.getPair().getMicroTime() == microtime ? 0 : noteYOffset) - (noteY - y);
							}
							if (dy > 0) {
								final float dscale = dsth > scale ? (dsth - scale) / 2 : 0;
								final float bottom = anchored ? lanes[lane].region.y + (dsty - (float) noteY)
										: lanes[lane].region.y - dscale;
								this.drawLongNote(sprite, lanes[lane].longImage, dstx, (float) (dsty + dy), dstw,
										(float) (dsty < bottom ? dsty - bottom : dy), dsth, lane,
										ln, !enableConstant || ln.getPair().getMicroTime() <= lnLimit);
							}
							// System.out.println(dy);
						}
					} else if (note instanceof MineNote) {
						// draw mine note
						if (note.getState() == 0 && tl.getMicroTime() >= microtime) {
							sprite.draw(lanes[lane].mineImage, dstx, dsty, dstw, dsth);
						}
					}
				}
				// hidden note
				if (config.isShowhiddennote() && tl.getMicroTime() >= microtime) {
					final Note hnote = tl.getHiddenNote(lane);
					if (hnote != null) {
						sprite.draw(lanes[lane].hiddenImage, lanes[lane].region.x + (anchored ? offsetX : 0),
								(float) noteY + (anchored ? offsetY : 0), lanes[lane].region.width + (anchored ? offsetW : 0),
								scale + (anchored ? offsetH : 0));
					}
				}
			}
		}
		// System.out.println("time :" + ltime + " y :" + yy + " real time : "
		// + (ltime * (hu - hl) / yy));
		
		//PMS見逃しPOOR描画
		// TODO dstnote2をレーン毎に変更
		if (lanes[firstLane].dstnote2 != Integer.MIN_VALUE) {
			//遅BADからノースピの速度で落下
			final long badTime = Math.abs( main.getJudgeManager().getJudgeWindow().getTime(NoteType.NOTE, 4, false));
			double stopTime;
			double orgy2 = lanes[firstLane].dstnote2;
			if(orgy2 < -lanes[firstLane].region.height) orgy2 = -lanes[firstLane].region.height;
			if(orgy2 > orgy) orgy2 = orgy;
			final double rxhs2 = (hu - hl);
			int nowPos = timelines.length - 1;
			for (int i = pos; i < timelines.length; i++) {
				final TimeLine tl = timelines[i];
				if (tl.getMicroTime() >= microtime) {
					nowPos = i;
					break;
				}
			}
			for (int i = nowPos; i >= 0 && y >= orgy2; i--) {
				final TimeLine tl = timelines[i];
				y = orgy;
				if (i + 1 < timelines.length) {
					int j;
					for (j = i; j + 1 < timelines.length && timelines[j + 1].getMicroTime() < microtime; j++) {
						if(timelines[j + 1].getMicroTime() > tl.getMicroTime() + tl.getMicroStop() + badTime) {
							stopTime = Math.max(tl.getMicroTime() + tl.getMicroStop() + badTime - timelines[j].getMicroTime() - timelines[j].getMicroStop(), 0);
							y -= (timelines[j + 1].getMicroTime() - timelines[j].getMicroTime() - timelines[j].getMicroStop() - stopTime) * rxhs2 * timelines[j].getBPM() / 240000000;
							//4分の画面上での長さ rxhs2 / 4 [pixel] 4分の時間 60 / BPM [second] 落下速度 rxhs2 * BPM / 240 [pixel/second]
						}
					}
					if(timelines[j].getMicroTime() + timelines[j].getMicroStop() < microtime) {
						if(microtime > tl.getMicroTime() + tl.getMicroStop() + badTime) {
							stopTime = Math.max(tl.getMicroTime() + tl.getMicroStop() + badTime - timelines[j].getMicroTime() - timelines[j].getMicroStop(), 0);
							y -= (microtime - timelines[j].getMicroTime() - timelines[j].getMicroStop() - stopTime) * rxhs2 * timelines[j].getBPM() / 240000000;
						}
					}
				} else {
					if(tl.getMicroTime() + tl.getMicroStop() < microtime) {
						if(microtime > tl.getMicroTime() + tl.getMicroStop() + badTime) {
							stopTime = Math.max(tl.getMicroTime() + tl.getMicroStop() + badTime - tl.getMicroTime() - tl.getMicroStop(), 0);
							y -= (microtime - tl.getMicroTime() - tl.getMicroStop() - stopTime) * rxhs2 * tl.getBPM() / 240000000;
						}
					}
				}
				// ノート描画
				for (int lane = firstLane; lane < laneLimit; lane++) {
					final float scale = lanes[lane].scale;
					final Note note = tl.getNote(lane);
					if (note != null) {
						if (note instanceof NormalNote) {
							// draw normal note
							//4分のタイミングでノートを拡大する
							float dstx = lanes[lane].region.x + (anchored ? offsetX : 0);
							float dsty = (float) y + (anchored ? offsetY : 0);
							float dstw = lanes[lane].region.width + (anchored ? offsetW : 0);
							float dsth = scale + (anchored ? offsetH : 0);
							final float expansionWidth = dstw, expansionHeight = dsth;
							if(skin.getNoteExpansionRate()[0] != 100 || skin.getNoteExpansionRate()[1] != 100) {
								if((now - main.getNowQuarterNoteTime()) < noteExpansionTime) {
									dstw *= 1 + (skin.getNoteExpansionRate()[0]/100.0f - 1) * (now - main.getNowQuarterNoteTime()) / noteExpansionTime;
									dsth *= 1 + (skin.getNoteExpansionRate()[1]/100.0f - 1) * (now - main.getNowQuarterNoteTime()) / noteExpansionTime;
									dstx -= (dstw - expansionWidth) / 2;
									dsty -= (dsth - expansionHeight) / 2;
								} else if((now - main.getNowQuarterNoteTime()) >= noteExpansionTime && (now - main.getNowQuarterNoteTime()) <= (noteExpansionTime + noteContractionTime)) {
									dstw *= 1 + (skin.getNoteExpansionRate()[0]/100.0f - 1) * (noteContractionTime - (now - main.getNowQuarterNoteTime() - noteExpansionTime)) / noteContractionTime;
									dsth *= 1 + (skin.getNoteExpansionRate()[1]/100.0f - 1) * (noteContractionTime - (now - main.getNowQuarterNoteTime() - noteExpansionTime)) / noteContractionTime;
									dstx -= (dstw - expansionWidth) / 2;
									dsty -= (dsth - expansionHeight) / 2;
								}
							}
							if ( ((note.getState() == 0 || note.getState() >= 4) && tl.getMicroTime() <= microtime) && y >= orgy2) {
								final TextureRegion s = lanes[lane].noteImage;
								if(y > orgy) sprite.draw(s, dstx,
										(float) (orgy + (anchored ? offsetY : 0) - (dsth - expansionHeight) / 2), dstw, dsth);
								else sprite.draw(s, dstx, dsty, dstw, dsth);
							}
						}
					}
				}
			}
		}
        } finally {
            if (visibilityClipped) sprite.popClip();
        }
	}

	public double getNowBPM() {
		return nowbpm;
	}

	public double getMinBPM() {
		return minbpm;
	}

	public double getMaxBPM() {
		return maxbpm;
	}

	public double getMainBPM() {
		return mainbpm;
	}

	final private void drawLongNote(SkinObjectRenderer sprite, TextureRegion[] longImage, float x, float y, float width, float height, float scale,
			int lane, LongNote ln, boolean showEnd) {
		// Fill the missing endpoint's area with body, keeping the resized start unchanged.
		final float bodyHeight = showEnd ? height - scale : height;
		if ((model.getLntype() == BMSModel.LNTYPE_HELLCHARGENOTE && ln.getType() == LongNote.TYPE_UNDEFINED)
				|| ln.getType() == LongNote.TYPE_HELLCHARGENOTE) {
			// HCN
			final AbstractJudgeManager judge = main.getJudgeManager();
			sprite.draw(
					longImage[judge.getProcessingLongNote(lane) == ln.getPair() ? 6
							: (judge.getPassingLongNote(lane) == ln && ln.getState() != 0
									? (judge.getHellChargeJudge(lane) ? 8 : 9) : 7)],
					x, y - height + scale, width, bodyHeight);
			if (showEnd) sprite.draw(longImage[4], x, y, width, scale);
			sprite.draw(longImage[5], x, y - height, width, scale);
		} else if ((model.getLntype() == BMSModel.LNTYPE_CHARGENOTE && ln.getType() == LongNote.TYPE_UNDEFINED)
				|| ln.getType() == LongNote.TYPE_CHARGENOTE) {
			// CN
			sprite.draw(longImage[main.getJudgeManager().getProcessingLongNote(lane) == ln.getPair() ? 2 : 3], x,
					y - height + scale, width, bodyHeight);
			if (showEnd) sprite.draw(longImage[0], x, y, width, scale);
			sprite.draw(longImage[1], x, y - height, width, scale);
		} else if ((model.getLntype() == BMSModel.LNTYPE_LONGNOTE && ln.getType() == LongNote.TYPE_UNDEFINED)
				|| ln.getType() == LongNote.TYPE_LONGNOTE) {
			// LN
			sprite.draw(longImage[main.getJudgeManager().getProcessingLongNote(lane) == ln.getPair() ? 2 : 3], x,
					y - height + scale, width, bodyHeight);
			sprite.draw(longImage[1], x, y - height, width, scale);
		}
	}

	public void dispose() {
		Optional.ofNullable(font).ifPresent(skin -> skin.dispose());
		font = null;
		Optional.ofNullable(judgearea).ifPresent(skin -> skin.dispose());
		judgearea = null;

	}

	private class JudgeAreaOverlay implements Disposable {

		private final Color[] color = { Color.valueOf("0000ff20"), Color.valueOf("00ff0020"), Color.valueOf("ffff0020"),
				Color.valueOf("ff800020"), Color.valueOf("ff000020") };

		private static TextureRegion white;

		public JudgeAreaOverlay() {
			Pixmap plainPixmap = new Pixmap(1,1, Pixmap.Format.RGBA8888);
			plainPixmap.drawPixel(0,0, Color.toIntBits(255,255,255,255));
			Texture plainTexture = new Texture(plainPixmap);
			white = new TextureRegion(plainTexture,0,0,1,1);
			plainPixmap.dispose();

		}

		private void draw(SkinObjectRenderer sprite, long microtime, SkinLane[] lanes, double rxhs, double hl, int firstLane, int laneLimit) {
			for (int lane = firstLane; lane < laneLimit; lane++) {
				final JudgeWindow window = main.getJudgeManager().getJudgeWindow();
				final NoteType type = main.getJudgeManager().isScratch(lane) ? NoteType.SCRATCH : NoteType.NOTE;
				for (int i = pos; i < timelines.length; i++) {
					final TimeLine tl = timelines[i];
					if (tl.getMicroTime() >= microtime) {
						double rate = (tl.getSection() - (i > 0 ? timelines[i - 1].getSection() : 0)) * (i > 0 ? timelines[i - 1].getScroll() : 1.0) * rxhs
								/ (tl.getMicroTime() - (i > 0
								? timelines[i - 1].getMicroTime() + timelines[i - 1].getMicroStop() : 0));
						for (int j = color.length - 1; j >= 0; j--) {
							sprite.setColor(color[j]);
							long nj = j > 0 ? window.getTime(type, j - 1, true) : 0;
							sprite.draw(white, lanes[lane].region.x, (float) (hl + nj * rate), lanes[lane].region.width,
									(float) ((window.getTime(type, j, true) - nj) * rate));
						}
						break;
					}
				}
			}

		}

		@Override
		public void dispose() {
			white.getTexture().dispose();
		}
	}
}
