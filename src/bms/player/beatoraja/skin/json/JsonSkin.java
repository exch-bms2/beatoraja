package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.skin.text.SkinText;
import bms.player.beatoraja.skin.property.*;

public class JsonSkin {
	public static class Insets {
		public float left, bottom, right, top;
	}

	public static class Skin {
		public Insets safeArea;

		public int type = -1;
		public int apiVersion = 1;
		public String[] requires = new String[0];
		public String[] optional = new String[0];
		public String name;
		public String author;
		public int w = 1280;
		public int h = 720;
		public int fadeout;
		public int input;
		public int scene;
		public int close;
		public int loadend;
		public int playstart;
		public int judgetimer = 1;
		public int finishmargin = 0;

		public Category[] category = new Category[0];
		public SkinList[] list = new SkinList[0];
		public RowTemplate[] rowTemplate = new RowTemplate[0];
		public Setting[] setting = new Setting[0];
		public Preset[] preset = new Preset[0];
		public Property[] property = new Property[0];
		public Filepath[] filepath = new Filepath[0];
		public Offset[] offset = new Offset[0];
		public CustomNumber[] number = new CustomNumber[0];
		public Shape[] shape = new Shape[0];
		public ThemeColor[] color = new ThemeColor[0];
		public Group[] group = new Group[0];
		public Source[] source = new Source[0];
		public Font[] font = new Font[0];
		public Image[] image = new Image[0];
		public ImageSet[] imageset = new ImageSet[0];
		public Value[] value = new Value[0];
		public FloatValue[] floatvalue = new FloatValue[0];
		public Text[] text = new Text[0];
		public Slider[] slider = new Slider[0];
		public Graph[] graph = new Graph[0];
		public GaugeGraph[] gaugegraph = new GaugeGraph[0];
		public JudgeGraph[] judgegraph = new JudgeGraph[0];
		public BPMGraph[] bpmgraph = new BPMGraph[0];
		public HitErrorVisualizer[] hiterrorvisualizer = new HitErrorVisualizer[0];
		public TimingVisualizer[] timingvisualizer = new TimingVisualizer[0];
		public TimingDistributionGraph[] timingdistributiongraph = new TimingDistributionGraph[0];
		public NoteSet note;
		public Gauge gauge;
		/** BATTLE の 2P のゲージ。BATTLE 以外では表示しない / The gauge of 2P, shown in BATTLE only */
		public Gauge gauge2P;
		public HiddenCover[] hiddenCover = new HiddenCover[0];
		public LiftCover[] liftCover = new LiftCover[0];
		public BGA bga;
		public SkinPreview skinpreview;
		public Practice practice;
		public Judge[] judge = new Judge[0];
		public SongList songlist;
		public PMchara[] pmchara = new PMchara[0];
		public SkinConfigurationProperty skinSelect;
		public CustomEvent[] customEvents = new CustomEvent[0];
		public CustomTimer[] customTimers = new CustomTimer[0];

		public Destination[] destination;
	}
	
	public static final class Values extends java.util.LinkedHashMap<String,String> {}

	public static class SkinList {
		public String id, source, template;
		public int x, y, visibleRows, rowHeight;
		public boolean scroll = true;
		/** Keep the selection on this visible line (from 1); zero scrolls only as far as needed. */
		public int cursorRow;
		/** Continue with the other end of the list around the cursor row. */
		public boolean wrap;
		/** Milliseconds to scroll to a new position, or zero to jump there. */
		public int duration;
		public String easing = "easeOutCubic";
		/** First visible item, kept between frames. */
		transient int first;
	}

	public static class RowTemplate {
		public String id;
		public Destination[] destination = new Destination[0];
	}

	public static class Setting {
		public String id, name, type, def;
		public Values visibleWhen;
	}

	public static class Preset {
		public String id, name;
		public Values values, visibleWhen;
	}

	public static class Property {
		public String id;
		public Values visibleWhen;
		public String category;
		public String name;
		public PropertyItem[] item = new PropertyItem[0];
		public String def;
	}

	public static class PropertyItem {
		public String id;
		public String name;
		public int op;
	}

	public static class Filepath {
		public String id;
		public Values visibleWhen;
		public String category;
		public String name;
		public String path;
		public String def;
	}

	public static class Offset {
		public String saveId;
		public Values visibleWhen;
		public String category;
		public String name;
		public int id;
		public boolean x;
		public boolean y;
		public boolean w;
		public boolean h;
		public boolean r;
		public boolean a;
	}

	/**
	 * スキン設定画面で編集する数値オプション (JSON/Luaのキーは "number")
	 */
	public static class CustomNumber {
		public String id;
		public Values visibleWhen;
		public String category;
		public String name;
		public int min;
		public int max;
		public int def;
	}

	public static class Category {
		public String name;
		public String[] item = new String[0];
	}

	public static class Source {
		public String id;
		public String path;
	}

	public static class Font {
		public String id;
		public String path;
		public FontFallback[] fallback = new FontFallback[0];
		public int type;
	}

	public static class FontFallback {
		public String path;
		public int type;
	}

	public static class ThemeColor {
		public String id, value, setting;
	}

	public static class Group {
		public String id;
		public String[] children = new String[0];
		/** Clip the children to the rectangle of the group's destination. */
		public boolean clip;
		public Layout layout;
	}

	/** Place a group's children one after another, in the order of children. */
	public static class Layout {
		public String type = "row";
		public float gap;
		public Insets padding = new Insets();
		/** Across and along the direction: start is left or top. */
		public String align = "start", justify = "start";
		/** Grow to the content: none, width, height or both. */
		public String fit = "none";
		/** Milliseconds to slide to a new arrangement, or zero to jump there. */
		public int duration;
		public String easing = "easeOutCubic";
	}

	public static class Pointer {
		public Event onClick, onRightClick, onPress, onRelease, onDoubleClick;
		public Event onMouseEnter, onMouseLeave, onWheel, onDrag, onFocus, onBlur;
		public String hitShape;
		public Rect hitRect;
	}

	public static class Shape extends Pointer {
		public String id, type = "rect", color = "#FFFFFF", borderColor = "#FFFFFF", endColor;
		public int radius, borderWidth, startAngle, sweep = 360;
		public float[] points;
		public Event act;
		public int click;
	}

	public static class Image extends Pointer {
		public int[] ninepatch;
		public String id;
		public String src;
		public int x;
		public int y;
		public int w;
		public int h;
		public int divx = 1;
		public int divy = 1;
		public TimerProperty timer;
		public int cycle;
		public int len;
		public int ref;
		public Event act;
		public int click = 0;
	}

	public static class ImageSet {
		transient String item;
		public String id;
		public int ref;
		public IntegerProperty value;
		public String[] images = new String[0];
		public Event act;
		public int click = 0;
	}

	public static class Value {
		transient String item;
		public String id;
		public String src;
		public int x;
		public int y;
		public int w;
		public int h;
		public int divx = 1;
		public int divy = 1;
		public TimerProperty timer;
		public int cycle;
		public int align;
		public int digit;
		public int padding;
		public int zeropadding;
		public int space;
		public int ref;
		public IntegerProperty value;
		public Value[] offset;
	}

	public static class FloatValue {
		public String id;
		public String src;
		public int x;
		public int y;
		public int w;
		public int h;
		public int divx = 1;
		public int divy = 1;
		public TimerProperty timer;
		public int cycle;
		public int align;
		public int fketa;
		public int iketa;
		public float gain = 1.0f;
		public boolean isSignvisible;
		public int padding;
		public int zeropadding;
		public int space;
		public int ref;
		public FloatProperty value;
		public Value[] offset;
	}

	public static class Text {
		transient String item;
		public String id;
		public String font;
		public int size;
		public int align;
		public int ref;
		public StringProperty value;
		public StringWriter event;
		public String constantText;
		public String setting;
		public boolean editable = false;
		public boolean wrapping = false;
		public int overflow = SkinText.OVERFLOW_OVERFLOW;
		public String outlineColor = "ffffff00";
		public float outlineWidth = 0;
		public String shadowColor = "ffffff00";
		public float shadowOffsetX = 0;
		public float shadowOffsetY = 0;
		public float shadowSmoothness = 0;
	}

	public static class Slider {
		public String id;
		public String src;
		public int x;
		public int y;
		public int w;
		public int h;
		public int divx = 1;
		public int divy = 1;
		public TimerProperty timer;
		public int cycle;
		public int angle;
		public int range;
		public int type;
		public boolean changeable = true;
		public FloatProperty value;
		public FloatWriter event;
		public boolean isRefNum = false;
		public int min = 0;
		public int max = 0;
	}

	public static class Graph {
		public String id;
		public String src;
		public int x;
		public int y;
		public int w;
		public int h;
		public int divx = 1;
		public int divy = 1;
		public TimerProperty timer;
		public int cycle;
		public int angle = 1;
		public int type;
		public FloatProperty value;
		public boolean isRefNum = false;
		public int min = 0;
		public int max = 0;
	}

	public static class GaugeGraph {
		 public String id;
		/** 表示するプレイヤー 1:1P 2:BATTLE の 2P / 1 for 1P, 2 for 2P in BATTLE */
		public int player = 1;
		 public String[] color;
		 public String assistClearBGColor = "440044";
		 public String assistAndEasyFailBGColor = "004444";
		 public String grooveFailBGColor = "004400";
		 public String grooveClearAndHardBGColor = "440000";
		 public String exHardBGColor = "444400";
		 public String hazardBGColor = "444444";
		 public String assistClearLineColor = "ff00ff";
		 public String assistAndEasyFailLineColor = "00ffff";
		 public String grooveFailLineColor = "00ff00";
		 public String grooveClearAndHardLineColor = "ff0000";
		 public String exHardLineColor = "ffff00";
		 public String hazardLineColor = "cccccc";
		 public String borderlineColor = "ff0000";
		 public String borderColor = "440000";
	}

	public static class JudgeGraph {
		public String id;
		/** 表示するプレイヤー 1:1P 2:BATTLE の 2P / 1 for 1P, 2 for 2P in BATTLE */
		public int player = 1;
		public int type;
		public int backTexOff = 0;
		public int delay = 500;
		public int orderReverse = 0;
		public int noGap = 0;
		public int noGapX = 0;
	}

	public static class BPMGraph {
		public String id;
		public int delay = 0;
		public int lineWidth = 2;
		public String mainBPMColor = "00ff00";
		public String minBPMColor = "0000ff";
		public String maxBPMColor = "ff0000";
		public String otherBPMColor = "ffff00";
		public String stopLineColor = "ff00ff";
		public String transitionLineColor = "7f7f7f";
	}

	public static class HitErrorVisualizer {
		public String id;
		/** 表示するプレイヤー 1:1P 2:BATTLE の 2P / 1 for 1P, 2 for 2P in BATTLE */
		public int player = 1;
		public int width = 301;
		public int judgeWidthMillis = 150;
		public int lineWidth = 1;
		public int colorMode = 1;
		public int hiterrorMode = 1;
		public int emaMode = 1;
		public String lineColor = "99CCFF80";
		public String centerColor = "FFFFFFFF";
		public String PGColor = "99CCFF80";
		public String GRColor = "F2CB3080";
		public String GDColor = "14CC8f80";
		public String BDColor = "FF1AB380";
		public String PRColor = "CC292980";
		public String emaColor = "FF0000FF";
		public float alpha = 0.1f;
		public int windowLength = 30;
		public int transparent = 0;
		public int drawDecay = 1;
	}

	public static class TimingVisualizer {
		public String id;
		/** 表示するプレイヤー 1:1P 2:BATTLE の 2P / 1 for 1P, 2 for 2P in BATTLE */
		public int player = 1;
		public int width = 301;
		public int judgeWidthMillis = 150;
		public int lineWidth = 1;
		public String lineColor = "00FF00FF";
		public String centerColor = "FFFFFFFF";
		public String PGColor = "000088FF";
		public String GRColor = "008800FF";
		public String GDColor = "888800FF";
		public String BDColor = "880000FF";
		public String PRColor = "000000FF";
		public int transparent = 0;
		public int drawDecay = 1;
	}

	public static class TimingDistributionGraph {
		public String id;
		/** 表示するプレイヤー 1:1P 2:BATTLE の 2P / 1 for 1P, 2 for 2P in BATTLE */
		public int player = 1;
		public int width = 301;
		public int lineWidth = 1;
		public String graphColor = "00FF00FF";
		public String averageColor = "FFFFFFFF";
		public String devColor = "FFFFFFFF";
		public String PGColor = "000088FF";
		public String GRColor = "008800FF";
		public String GDColor = "888800FF";
		public String BDColor = "880000FF";
		public String PRColor = "000000FF";
		public int drawAverage = 1;
		public int drawDev = 1;
	}

	public static class NoteSet {
		public String id;
		public String[] note = new String[0];
		public String[] lnstart = new String[0];
		public String[] lnend = new String[0];
		public String[] lnbody = new String[0];
		public String[] lnbodyActive = new String[0];
		public String[] lnactive = new String[0];
		public String[] hcnstart = new String[0];
		public String[] hcnend = new String[0];
		public String[] hcnbody = new String[0];
		public String[] hcnactive = new String[0];
		public String[] hcnbodyActive = new String[0];
		public String[] hcndamage = new String[0];
		public String[] hcnbodyMiss = new String[0];
		public String[] hcnreactive = new String[0];
		public String[] hcnbodyReactive = new String[0];
		public String[] mine = new String[0];
		public String[] hidden = new String[0];
		public String[] processed = new String[0];
		public Animation[] dst = new Animation[0];
		public int dst2 = Integer.MIN_VALUE;
		public int[] expansionrate = {100,100};
		public float[] size = new float[0];
		public Destination[] group = new Destination[0];
		public Destination[] bpm = new Destination[0];
		public Destination[] stop = new Destination[0];
		public Destination[] time = new Destination[0];
	}

	public static class Gauge {
		public String id;
		public String[] nodes;
		public int parts = 50;
		public int type;
		public int range = 3;
		public int cycle = 33;
		public int starttime = 0;
		public int endtime = 500;
	}

	public static class HiddenCover {
		public String id;
		public String src;
		public int x;
		public int y;
		public int w;
		public int h;
		public int divx = 1;
		public int divy = 1;
		public TimerProperty timer;
		public int cycle;
		public int disapearLine = -1;
		public boolean isDisapearLineLinkLift = true;
	}

	public static class LiftCover {
		public String id;
		public String src;
		public int x;
		public int y;
		public int w;
		public int h;
		public int divx = 1;
		public int divy = 1;
		public TimerProperty timer;
		public int cycle;
		public int disapearLine = -1;
		public boolean isDisapearLineLinkLift = false;
	}

	public static class BGA {
		public String id;
	}

	public static class SkinPreview {
		public String id;
	}

	/**
	 * Practice mode configuration area in a play skin.
	 *
	 * <p>The visual contents are defined by the usual skin objects. This object
	 * only enables the skin-based Practice UI and configures its visible row count.</p>
	 */
	public static class Practice {
		public String id;
		public int visibleItems = 10;
	}

	public static class Judge {
		public String id;
		public int index;
		public Destination[] images = new Destination[0];
		public Destination[] numbers = new Destination[0];
		public boolean shift;
	}

	public static class SongList {
		public String id;
		public int center;
		public int[] clickable = new int[0];
		public Destination[] listoff = new Destination[0];
		public Destination[] liston = new Destination[0];
		public Destination[] text = new Destination[0];
		public Destination[] level = new Destination[0];
		public Destination[] lamp = new Destination[0];
		public Destination[] playerlamp = new Destination[0];
		public Destination[] rivallamp = new Destination[0];
		public Destination[] trophy = new Destination[0];
		public Destination[] label = new Destination[0];
		public Destination graph;
	}

	public static class Destination extends Pointer implements Cloneable {
		public String when, action;
		public String anchor;
		public Insets margin;
		public boolean fit = true;
		/** In a layout: cover the whole group, or take only the width that is needed. */
		public boolean fill, autoWidth;
		public String mask, maskSource, shader, composite;
		public boolean invertMask;
		public float strength = 1, maskRadius = .15f;

		boolean hasEffect() {
			return mask != null || maskSource != null || shader != null || composite != null || invertMask;
		}
		transient StringProperty rowValue;
		transient IntegerProperty rowNumber;
		/** Group of a generated list row. */
		transient String group;
		/** Motion of a generated list row, and the lower and upper edge of the list when this row may cross them. */
		transient ListMotion motion;
		transient int rowHeight;
		transient int[] edges;
		transient Event rowEvent;
		Destination copy() {
			try { return (Destination)clone(); }
			catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
		}
		public String id;
		public int blend;
		public int filter;
		public TimerProperty timer;
		public int loop;
		public int center;
		public int offset;
		/** Offset-size anchor (1-9: keypad positions, 0: legacy behavior), independent of rotation center. */
		public int offsetcenter;
		public int[] offsets = new int[0];
		public int stretch = -1;
		public DestinationOption[] op = new DestinationOption[0];
		public BooleanProperty draw;
		public Animation[] dst = new Animation[0];
		public Rect mouseRect;

		public int[] getOptionIds() {
			return java.util.Arrays.stream(op != null ? op : new DestinationOption[0])
					.filter(option -> option != null && option.property == null && option.id != 0)
					.mapToInt(option -> option.id)
					.toArray();
		}

		public BooleanProperty[] getDrawConditions() {
			return java.util.Arrays.stream(op != null ? op : new DestinationOption[0])
					.filter(option -> option != null && option.property != null)
					.map(option -> option.property)
					.toArray(BooleanProperty[]::new);
		}
	}

	/** A destination condition represented by either a numeric option ID or a BooleanProperty. */
	public static class DestinationOption {
		public int id;
		public BooleanProperty property;

		public DestinationOption() {
		}

		public DestinationOption(int id) {
			this.id = id;
		}

		public DestinationOption(BooleanProperty property) {
			this.property = property;
		}
	}

	public static class Rect {
		public int x;
		public int y;
		public int w;
		public int h;
	}

	public static class Animation implements Cloneable {
		Animation copy() {
			try { return (Animation)clone(); }
			catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
		}
		public String color, easing;
		public int time = Integer.MIN_VALUE;

		public int x = Integer.MIN_VALUE;
		public int y = Integer.MIN_VALUE;
		public int w = Integer.MIN_VALUE;
		public int h = Integer.MIN_VALUE;

		public int clip_x = Integer.MIN_VALUE;
		public int clip_y = Integer.MIN_VALUE;
		public int clip_w = Integer.MIN_VALUE;
		public int clip_h = Integer.MIN_VALUE;

		public int acc = Integer.MIN_VALUE;

		public int a = Integer.MIN_VALUE;
		public int r = Integer.MIN_VALUE;
		public int g = Integer.MIN_VALUE;
		public int b = Integer.MIN_VALUE;

		public int angle = Integer.MIN_VALUE;

		/** Groups only. scale sets both axes; NaN keeps the previous frame's value. */
		public float scale = Float.NaN, scaleX = Float.NaN, scaleY = Float.NaN;

	}

	public static class PMchara {
		public String id;
		public String src;
		public int color = 1;
		public int type = Integer.MIN_VALUE;
		public int side = 1;
	}

	public static class SkinConfigurationProperty {
		public String[] customBMS;
		public int defaultCategory = 0;
		public int customPropertyCount = -1;
		public int customOffsetStyle = 0;
	}

	public static class CustomEvent {
		public int id;
		public Event action;
		public BooleanProperty condition;
		public int minInterval;
	}

	public static class CustomTimer {
		public int id;
		public TimerProperty timer;
	}
}
