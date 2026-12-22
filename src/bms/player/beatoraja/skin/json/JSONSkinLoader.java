package bms.player.beatoraja.skin.json;

import static bms.player.beatoraja.Resolution.*;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;

import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.*;

import bms.player.beatoraja.*;
import bms.player.beatoraja.config.SkinConfigurationSkin;
import bms.player.beatoraja.play.SkinNote;
import bms.player.beatoraja.play.bga.BGAProcessor;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.SkinHeader.CustomItem;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.skin.property.BooleanProperty;
import bms.player.beatoraja.video.VideoFormat;

/**
 * JSONスキンローダー
 * 
 * @author exch
 */
public class JSONSkinLoader extends SkinLoader {
	private Skin loadingSkin;

	protected Resolution dstr;
	protected boolean usecim;
	protected int bgaExpand = -1;

	protected JsonSkin.Skin sk;
	private int notesOffsetCenter;

	Map<String, SourceData> sourceMap;
	Map<String, SkinTextBitmap.SkinTextBitmapSource> bitmapSourceMap;
	Map<String, SkinFontSource> fontSourceMap;

	protected final SkinLuaAccessor lua;

	protected ObjectMap<String, String> filemap = new ObjectMap<String, String>();

	protected JsonSkinSerializer serializer;

	private SkinImagePrefetcher prefetcher;
	
	protected static class SourceData {
		public final String path;
		public boolean loaded = false;
		public Object data;
		/** Resolved once: a wildcard path picks a random file, and prefetch and load must agree. */
		File file;
		
		public SourceData(String path) {
			this.path = path;
		}
	}

	/**
	 * ヘッダの読み込みに使われるコンストラクタ
	 */
	public JSONSkinLoader() {
		this(null);
	}

	public JSONSkinLoader(SkinLuaAccessor lua) {
		this.lua = lua;
		dstr = HD;
		usecim = false;
	}

	/**
	 * スキン本体の読み込みに使われるコンストラクタ
	 * @param state
	 * @param c
	 */
	public JSONSkinLoader(MainState state, Config c) {
		this(state, c, new SkinLuaAccessor(true));
	}

	public JSONSkinLoader(MainState state, Config c, SkinLuaAccessor lua) {
		this.lua = lua;
		dstr = c.getResolution();
		usecim = false;
		bgaExpand = c.getBgaExpand();
		lua.exportMainStateAccessor(state);
		lua.exportUtilities(state);
	}

	public Skin loadSkin(Path p, SkinType type, SkinConfig.Property property) {
		return load(p, type, property);
	}

	public SkinHeader loadHeader(Path p) {
		serializer = new JsonSkinSerializer(lua, path -> getPath(path, filemap));
		SkinHeader header = null;
		try {
			if(lua != null) {
				lua.setDirectory(p.getParent());
			}
			Json json = new Json();
			json.setIgnoreUnknownFields(true);
			serializer.setSerializers(json, null, p);
			try (Reader reader = new FileReader(p.toFile())) {
				sk = json.fromJson(JsonSkin.Skin.class, reader);
			}
			if (sk == null) {
				Logger.getGlobal().warning("JSONスキンファイルのルート値がnullです : " + p);
				return null;
			}
			header = loadJsonSkinHeader(sk, p);
		} catch (IOException | SerializationException e) {
			Logger.getGlobal().warning("JSONスキンファイルのヘッダ読み込み失敗 : " + p + " : " + e.getMessage());
		}
		return header;
	}

	private static boolean compatible(JsonSkin.Skin skin, Path path) {
		String problem = SkinApi.incompatibility(skin.apiVersion, skin.requires);
		if (problem == null) return true;
		Logger.getGlobal().warning(path + " : " + problem);
		return false;
	}

	protected SkinHeader loadJsonSkinHeader(JsonSkin.Skin sk, Path p) {
		if (!compatible(sk, p)) return null;
		SkinHeader header = null;
		try {
			if (sk.type != -1) {
				header = new SkinHeader();
				header.setSkinType(SkinType.getSkinTypeById(sk.type));
				header.setName(sk.name != null ? sk.name : "");
				header.setAuthor(sk.author != null ? sk.author : "");
				header.setPath(p);
				header.setType(SkinHeader.TYPE_BEATORJASKIN);

				ObjectMap<JsonSkin.Category, SkinHeader.CustomItem[]> categories = new ObjectMap<JsonSkin.Category, SkinHeader.CustomItem[]>();
				for(JsonSkin.Category category : sk.category) {
					categories.put(category, new SkinHeader.CustomItem[category.item.length]);
				}
				
				SkinHeader.CustomOption[] options = new SkinHeader.CustomOption[sk.property.length];
				for (int i = 0; i < sk.property.length; i++) {
					JsonSkin.Property pr = sk.property[i];

					int[] op = new int[pr.item.length];
					String[] name = new String[pr.item.length];
					for (int j = 0; j < pr.item.length; j++) {
						op[j] = pr.item[j].op;
						name[j] = pr.item[j].name;
					}
					options[i] = new SkinHeader.CustomOption(pr.id != null ? pr.id : pr.name, op, name, pr.def);
					options[i].label = pr.name != null ? pr.name : options[i].name;
					options[i].visibleWhen = pr.visibleWhen;
					options[i].choices = Arrays.stream(pr.item).map(item -> item.id).toArray(String[]::new);
					
					for(JsonSkin.Category category : sk.category) {
						for(int index = 0;index < category.item.length;index++) {
							if(category.item[index].equals(pr.category)) {
								categories.get(category)[index] = options[i];
							}
						}
					}
				}
				header.setCustomOptions(options);

				SkinHeader.CustomFile[] files = new SkinHeader.CustomFile[sk.filepath.length];
				for (int i = 0; i < sk.filepath.length; i++) {
					JsonSkin.Filepath pr = sk.filepath[i];
					files[i] = new SkinHeader.CustomFile(pr.id != null ? pr.id : pr.name, p.getParent().toString() + "/" + pr.path, pr.def);
					files[i].label = pr.name != null ? pr.name : files[i].name;
					files[i].visibleWhen = pr.visibleWhen;
					for(JsonSkin.Category category : sk.category) {
						for(int index = 0;index < category.item.length;index++) {
							if(category.item[index].equals(pr.category)) {
								categories.get(category)[index] = files[i];
							}
						}
					}
				}
				header.setCustomFiles(files);

				int offsetLengthAddition = switch (header.getSkinType()) {
					case PLAY_5KEYS, PLAY_7KEYS, PLAY_9KEYS, PLAY_10KEYS, PLAY_14KEYS, PLAY_24KEYS, PLAY_24KEYS_DOUBLE,
					PLAY_5KEYS_BATTLE, PLAY_7KEYS_BATTLE, PLAY_9KEYS_BATTLE, PLAY_24KEYS_BATTLE -> 4;
					default -> 0;
				};
				SkinHeader.CustomOffset[] offsets = new SkinHeader.CustomOffset[sk.offset.length + offsetLengthAddition];
				for (int i = 0; i < sk.offset.length; i++) {
					JsonSkin.Offset pr = sk.offset[i];
					offsets[i] = new SkinHeader.CustomOffset(pr.saveId != null ? pr.saveId : pr.name, pr.id, pr.x, pr.y, pr.w, pr.h, pr.r, pr.a);
					offsets[i].label = pr.name != null ? pr.name : offsets[i].name;
					offsets[i].visibleWhen = pr.visibleWhen;
					for(JsonSkin.Category category : sk.category) {
						for(int index = 0;index < category.item.length;index++) {
							if(category.item[index].equals(pr.category)) {
								categories.get(category)[index] = offsets[i];
							}
						}
					}
				}
				switch (header.getSkinType()) {
					case PLAY_5KEYS, PLAY_7KEYS, PLAY_9KEYS, PLAY_10KEYS, PLAY_14KEYS, PLAY_24KEYS, PLAY_24KEYS_DOUBLE,
					PLAY_5KEYS_BATTLE, PLAY_7KEYS_BATTLE, PLAY_9KEYS_BATTLE, PLAY_24KEYS_BATTLE -> {
						offsets[sk.offset.length + 0] = new SkinHeader.CustomOffset("All offset(%)", SkinProperty.OFFSET_ALL, true, true, true, true, false, false);
						offsets[sk.offset.length + 1] = new SkinHeader.CustomOffset("Notes offset", SkinProperty.OFFSET_NOTES_1P, false, false, false, true, false, false);
						offsets[sk.offset.length + 2] = new SkinHeader.CustomOffset("Judge offset", SkinProperty.OFFSET_JUDGE_1P, true, true, true, true, false, true);
						offsets[sk.offset.length + 3] = new SkinHeader.CustomOffset("Judge Detail offset", SkinProperty.OFFSET_JUDGEDETAIL_1P, true, true, true, true, false, true);					
					}
				}
				header.setCustomOffsets(offsets);

				SkinHeader.CustomNumber[] numbers = new SkinHeader.CustomNumber[sk.number.length];
				for (int i = 0; i < sk.number.length; i++) {
					JsonSkin.CustomNumber pr = sk.number[i];
					numbers[i] = new SkinHeader.CustomNumber(pr.id != null ? pr.id : pr.name, pr.min, pr.max, pr.def);
					numbers[i].label = pr.name != null ? pr.name : numbers[i].name;
					numbers[i].visibleWhen = pr.visibleWhen;
					for(JsonSkin.Category category : sk.category) {
						for(int index = 0;index < category.item.length;index++) {
							if(category.item[index].equals(pr.category)) {
								categories.get(category)[index] = numbers[i];
							}
						}
					}
				}
				header.setCustomNumbers(numbers);
				
				SkinHeader.CustomCategory[] category = new SkinHeader.CustomCategory[sk.category.length];
				for(int i = 0;i < sk.category.length;i++) {
					JsonSkin.Category pr = sk.category[i];
					Array<SkinHeader.CustomItem> array = new Array<CustomItem>();
					for(SkinHeader.CustomItem item : categories.get(pr)) {
						if(item != null) {
							array.add(item);
						}
					}
					category[i] = new SkinHeader.CustomCategory(pr.name, array.toArray(SkinHeader.CustomItem.class)); 
				}
				header.setCustomCategories(category);
				header.settings().configure(sk.setting, sk.preset);
			}
		} catch (Throwable e) {
			Logger.getGlobal().warning(p + " : " + e);
			return null;
		}
		return header;
	}

	public Skin load(Path p, SkinType type, SkinConfig.Property property) {
		serializer = new JsonSkinSerializer(lua, path -> getPath(path, filemap));
		Skin skin = null;
		var headerPhase = SkinLoadEvents.begin("header");
		SkinHeader header = loadHeader(p);
		SkinLoadEvents.end(headerPhase, p.toString());
		if(header == null) {
			if (lua != null) lua.dispose();
			return null;
		}
		try {
			header.setSkinConfigProperty(property);
			if(lua != null) {
				lua.setDirectory(p.getParent());
			}
			Json json = new Json();
			json.setIgnoreUnknownFields(true);

			serializer.setSerializers(json, getEnabledOptions(header), p);
			
			filemap = new ObjectMap<>();
			for(SkinHeader.CustomFile customFile : header.getCustomFiles()) {
				if(customFile.getSelectedFilename() != null) {
					filemap.put(customFile.path, customFile.getSelectedFilename());
				}
			}

			lua.exportSkinProperty(header, property, (String path) -> {
				return getPath(p.getParent().toString() + "/" + path, filemap).getPath();
			});

			var parse = SkinLoadEvents.begin("json-parse");
			sk = json.fromJson(JsonSkin.Skin.class, new FileReader(p.toFile()));
			SkinLoadEvents.end(parse, p.toString());
			skin = loadJsonSkin(header, sk, type, property, p);
		} catch (FileNotFoundException e) {
			Logger.getGlobal().severe("JSONスキンファイルが見つかりません : " + p.toString());
		} catch (Throwable e) {
			Logger.getGlobal().severe("JSONスキン読み込み失敗 : " + p + " : " + e);
			e.printStackTrace();
		}
		if (skin == null && lua != null) lua.dispose();
		return skin;
	}

	protected HashSet<Integer> getEnabledOptions(SkinHeader header) {
		HashSet<Integer> enabledOptions = new HashSet<>();
		for (SkinHeader.CustomOption customOption : header.getCustomOptions()) {
			enabledOptions.add(customOption.getSelectedOption());	
		}		
		return enabledOptions;
	}

	protected Skin loadJsonSkin(SkinHeader header, JsonSkin.Skin sk, SkinType type, SkinConfig.Property property, Path p){
		if (!compatible(sk, p)) return null;
		ListRows.expand(sk,type);
		for (var color : sk.color) if (color.setting != null)
			color.value = header.settings().read(property,color.setting);
		for (var text : sk.text) if (text.setting != null)
			text.constantText = header.settings().read(property,text.setting);
		var sandbox = bms.player.beatoraja.preview.PreviewGuard.current();
		boolean strict = sandbox != null && sandbox.isReloading();
		if (strict || Boolean.getBoolean("beatoraja.skin.validate")) {
			var issues = SkinValidator.validate(sk, type);
			for (String issue : issues) Logger.getGlobal().warning(p + " : " + issue);
			if (strict && !issues.isEmpty()) return null;
		}
		this.sk = sk;
		notesOffsetCenter = property != null ? property.getNotesOffsetCenter() : 0;
		Skin skin = null;
		try {
			Resolution src = HD;
			for(Resolution r : Resolution.values()) {
				if(sk.w == r.width && sk.h == r.height) {
					src = r;
					break;
				}
			}

			sourceMap = new HashMap<>();
			bitmapSourceMap = new HashMap<>();
			fontSourceMap = new HashMap<>();

			final JsonSkinObjectLoader objectLoader = switch(type) {
				case MUSIC_SELECT ->  new JsonSelectSkinObjectLoader(this);
				case PLAY_5KEYS, PLAY_7KEYS, PLAY_9KEYS, PLAY_10KEYS, PLAY_14KEYS, PLAY_24KEYS, PLAY_24KEYS_DOUBLE,
					PLAY_5KEYS_BATTLE, PLAY_7KEYS_BATTLE, PLAY_9KEYS_BATTLE, PLAY_24KEYS_BATTLE ->  new JsonPlaySkinObjectLoader(this);
				case DECIDE -> new JsonDecideSkinObjectLoader(this);
				case RESULT -> new JsonResultSkinObjectLoader(this);
				case COURSE_RESULT -> new JsonCourseResultSkinObjectLoader(this);
				case SKIN_SELECT -> new JsonSkinConfigurationSkinObjectLoader(this);
				case KEY_CONFIG -> new JsonKeyConfigurationSkinObjectLoader(this);
				default -> new JsonKeyConfigurationSkinObjectLoader(this);
			};
			
			header.setSourceResolution(src);
			header.setDestinationResolution(dstr);
			skin = objectLoader.getSkin(header);
			loadingSkin = skin;
			if (lua != null) skin.addResource(lua);
			
			IntIntMap op = new IntIntMap();
			for (SkinHeader.CustomOption option : header.getCustomOptions()) {
				for (int i = 0; i < option.option.length; i++) {
					op.put(option.option[i], option.option[i] == option.getSelectedOption() ? 1 : 0);
				}
			}
			skin.setOption(op);

			IntMap<SkinConfig.Offset> offset = new IntMap<>();
			for (SkinHeader.CustomOffset of : header.getCustomOffsets()) {
				offset.put(of.id, of.getOffset());
			}
			skin.setOffset(offset);

			skin.setFadeout(sk.fadeout);
			skin.setInput(sk.input);
			skin.setScene(sk.scene);
			
			for(JsonSkin.Source source : sk.source) {
				sourceMap.put(source.id, new SourceData(source.path));
			}
			startImagePrefetch(p);

			var ui = new SkinUi(sk);
			// Parents must prepare before their children regardless of destination order.
			for (var dst : ui.groupDestinations()) {
				var group = ui.group(dst.id);
				ui.bindGroup(skin, group, dst);
				setEffect(group, dst, p);
				skin.add(group);
				setDestination(skin, group, dst);
			}
			for (JsonSkin.Destination dst : sk.destination) {
				if (ui.group(dst.id) != null) continue;
				SkinObject obj = ui.shape(skin, dst);
				try {
					int id = Integer.parseInt(dst.id);
					if (id < 0) {
						obj = new SkinImage(-id);
					}
				} catch (Exception e) {

				}
				if (obj == null) {
					if(objectLoader != null) {
						SkinObject sobj = objectLoader.loadSkinObject(skin, sk, dst, p);
						if(sobj != null) {
							obj = sobj;
						}
					}
				}

				if (obj != null) {
					if (dst.rowEvent != null) obj.setClickevent(dst.rowEvent);
					ui.bind(skin, obj, dst);
					if (dst.motion != null) {
						var motion = dst.motion;
						float height = dst.rowHeight * (float)skin.getScaleY();
						obj.setScroll(state -> (float)(motion.shift(state) * height));
						if (dst.edges != null)
							obj.setScrollEdges(dst.edges[0] * (float)skin.getScaleY(), dst.edges[1] * (float)skin.getScaleY());
					}
					setEffect(obj, dst, p);
					skin.add(obj);
					setDestination(skin, obj, dst);
				}
			}

			if (sk.skinSelect != null && skin instanceof  SkinConfigurationSkin) {
				SkinConfigurationSkin skinSelect = (SkinConfigurationSkin) skin;
				skinSelect.setCustomOffsetStyle(sk.skinSelect.customOffsetStyle);
				skinSelect.setDefaultSkinType(sk.skinSelect.defaultCategory);
				skinSelect.setSampleBMS(sk.skinSelect.customBMS);
				if (sk.skinSelect.customPropertyCount > 0) {
					skinSelect.setCustomPropertyCount(sk.skinSelect.customPropertyCount);
				} else {
					int count = 0;
					for (JsonSkin.Image image : sk.image) {
						if (image.act != null && SkinPropertyMapper.isSkinCustomizeButton(image.act.getEventId())) {
							int index = SkinPropertyMapper.getSkinCustomizeIndex(image.act.getEventId());
							if (count <= index)
								count = index + 1;
						}
					}
					for (JsonSkin.ImageSet imageSet : sk.imageset) {
						if (imageSet.act != null && SkinPropertyMapper.isSkinCustomizeButton(imageSet.act.getEventId())) {
							int index = SkinPropertyMapper.getSkinCustomizeIndex(imageSet.act.getEventId());
							if (count <= index)
								count = index + 1;
						}
					}
					skinSelect.setCustomPropertyCount(count);
				}
			}

			if (sk.customEvents != null) {
				for (JsonSkin.CustomEvent event : sk.customEvents) {
					skin.addCustomEvent(new CustomEvent(event.id, event.action, event.condition, event.minInterval));
				}
			}

			if (sk.customTimers != null) {
				for (JsonSkin.CustomTimer timer : sk.customTimers) {
					skin.addCustomTimer(new CustomTimer(timer.id, timer.timer));
				}
			}

		} catch (Throwable e) {
			if (skin != null) {
				try {
					skin.dispose();
				} catch (Throwable cleanupFailure) {
					e.addSuppressed(cleanupFailure);
				}
			}
			Logger.getGlobal().log(java.util.logging.Level.WARNING, "スキン構築失敗 : " + p + " : " + e, e);
			return null;
		} finally {
			loadingSkin = null;
			if (prefetcher != null) {
				prefetcher.awaitAll();
				prefetcher = null;
			}
		}
		return skin;
	}

	/** Starts decoding, on worker threads, the images that destinations can reach. */
	private void startImagePrefetch(Path p) {
		var phase = SkinLoadEvents.begin("prefetch-start");
		final List<String> paths = new ArrayList<>();
		for (String srcid : JsonSkinSourceReferences.collect(sk)) {
			final SourceData data = sourceMap.get(srcid);
			if (data == null || data.path == null) {
				continue;
			}
			final File file = resolveSourceFile(data, p);
			if (!isMovie(file)) {
				paths.add(file.getPath());
			}
		}
		prefetcher = SkinImagePrefetcher.start(paths, usecim);
		SkinLoadEvents.end(phase, null, prefetcher.size());
	}

	File resolveSourceFile(SourceData data, Path p) {
		if (data.file == null) {
			data.file = getPath(p.getParent().toString() + "/" + data.path, filemap);
		}
		return data.file;
	}

	private static boolean isMovie(File file) {
		final String name = file.getName().toLowerCase(Locale.ROOT);
		for (String mov : VideoFormat.getAllExtensions()) {
			if (name.endsWith("." + mov)) {
				return true;
			}
		}
		return false;
	}

	/** Waits for the prefetched decode of this image, if any, before it is turned into a texture. */
	void awaitPrefetch(String path) {
		if (prefetcher != null) {
			prefetcher.await(path);
		}
	}

	SkinFontSource getFontSource(String fontPath, String[] fallbackFontPaths) {
		var key = createFontSourceKey(fontPath, fallbackFontPaths);
		return fontSourceMap.computeIfAbsent(key, ignored -> {
			SkinFontSource source = new SkinFontSource(fontPath, fallbackFontPaths);
			registerResource(source);
			return source;
		});
	}

	void registerResource(Disposable resource) {
		if (loadingSkin != null) {
			if (resource instanceof Texture texture) {
				loadingSkin.addResource(texture);
			} else {
				loadingSkin.addResource(resource);
			}
		}
	}

	private static String createFontSourceKey(String fontPath, String[] fallbackFontPaths) {
		var key = new java.lang.StringBuilder(fontPath == null ? "" : fontPath).append('\0');
		if (fallbackFontPaths != null) {
			for (var fallbackFontPath : fallbackFontPaths) {
				key.append(fallbackFontPath == null ? "" : fallbackFontPath).append('\0');
			}
		}
		return key.toString();
	}

	int resolveOffsetCenter(SkinObject obj, JsonSkin.Destination dst) {
		if (obj instanceof SkinNote && notesOffsetCenter != 0) {
			return notesOffsetCenter;
		}
		return dst.offsetcenter;
	}

	private void setEffect(SkinObject obj, JsonSkin.Destination dst, Path p) {
		if (!dst.hasEffect()) return;
		if (obj.getImageType() == Skin.SkinObjectRenderer.TYPE_FFMPEG)
			throw new IllegalArgumentException("Movie effect unsupported: " + dst.id);
		Object mask = dst.maskSource == null ? null : getSource(dst.maskSource, p);
		if (dst.maskSource != null && !(mask instanceof Texture))
			throw new IllegalArgumentException("Expected a mask texture: " + dst.maskSource);
		obj.setEffect(new SkinEffect(dst, (Texture)mask));
	}

	private void setDestination(Skin skin, SkinObject obj, JsonSkin.Destination dst) {
		obj.setOffsetCenter(resolveOffsetCenter(obj, dst));
		JsonSkin.Animation prev = null;
		for (JsonSkin.Animation a : dst.dst) {
			if (prev == null) {
				a.time = (a.time == Integer.MIN_VALUE ? 0 : a.time);
				a.x = (a.x == Integer.MIN_VALUE ? 0 : a.x);
				a.y = (a.y == Integer.MIN_VALUE ? 0 : a.y);
				a.w = (a.w == Integer.MIN_VALUE ? 0 : a.w);
				a.h = (a.h == Integer.MIN_VALUE ? 0 : a.h);
				a.acc = (a.acc == Integer.MIN_VALUE ? 0 : a.acc);
				a.angle = (a.angle == Integer.MIN_VALUE ? 0 : a.angle);
				a.a = (a.a == Integer.MIN_VALUE ? 255 : a.a);
				a.r = (a.r == Integer.MIN_VALUE ? 255 : a.r);
				a.g = (a.g == Integer.MIN_VALUE ? 255 : a.g);
				a.b = (a.b == Integer.MIN_VALUE ? 255 : a.b);
			} else {
				a.time = (a.time == Integer.MIN_VALUE ? prev.time : a.time);
				a.x = (a.x == Integer.MIN_VALUE ? prev.x : a.x);
				a.y = (a.y == Integer.MIN_VALUE ? prev.y : a.y);
				a.w = (a.w == Integer.MIN_VALUE ? prev.w : a.w);
				a.h = (a.h == Integer.MIN_VALUE ? prev.h : a.h);
				a.acc = (a.acc == Integer.MIN_VALUE ? prev.acc : a.acc);
				a.angle = (a.angle == Integer.MIN_VALUE ? prev.angle : a.angle);
				a.a = (a.a == Integer.MIN_VALUE ? prev.a : a.a);
				a.r = (a.r == Integer.MIN_VALUE ? prev.r : a.r);
				a.g = (a.g == Integer.MIN_VALUE ? prev.g : a.g);
				a.b = (a.b == Integer.MIN_VALUE ? prev.b : a.b);
				a.clip_x = (a.clip_x == Integer.MIN_VALUE ? prev.clip_x : a.clip_x);
				a.clip_y = (a.clip_y == Integer.MIN_VALUE ? prev.clip_y : a.clip_y);
				a.clip_w = (a.clip_w == Integer.MIN_VALUE ? prev.clip_w : a.clip_w);
				a.clip_h = (a.clip_h == Integer.MIN_VALUE ? prev.clip_h : a.clip_h);
			}
			BooleanProperty[] draw = dst.getDrawConditions();
			if (dst.draw != null) {
				draw = Arrays.copyOf(draw, draw.length + 1);
				draw[draw.length - 1] = dst.draw;
			}
			skin.setDestination(obj, a.time, a.x, a.y, a.w, a.h, a.acc, a.a, a.r, a.g, a.b, dst.blend, dst.filter,
					a.angle, dst.center, dst.loop, dst.timer, dst.getOptionIds(), draw);
			if (a.clip_x != Integer.MIN_VALUE && a.clip_y != Integer.MIN_VALUE && a.clip_w != Integer.MIN_VALUE && a.clip_h != Integer.MIN_VALUE) {
				skin.setDestinationClip(obj, a.time, a.clip_x, a.clip_y, a.clip_w, a.clip_h);
			}
			if (dst.mouseRect != null) {
				skin.setMouseRect(obj, dst.mouseRect.x, dst.mouseRect.y, dst.mouseRect.w, dst.mouseRect.h);
			}
			prev = a;
		}

		for (var frame : dst.dst) {
			if (frame.easing != null) {
				obj.setEasing(Arrays.stream(dst.dst).map(a -> a.easing).toArray(String[]::new));
				break;
			}
		}
		int[] offsets = new int[dst.offsets.length + 1];
		for(int i = 0; i < dst.offsets.length; i++) {
			offsets[i] = dst.offsets[i];
		}
		offsets[dst.offsets.length] = dst.offset;
		obj.setOffsetID(offsets);
		if (dst.stretch >= 0) {
			obj.setStretch(dst.stretch);
		}
	}
	
	void checkSource(SourceData data, Path p, String srcid, File imagefile) {
		if (data.data == null) {
			var sandbox = bms.player.beatoraja.preview.PreviewGuard.current();
			String message = p + " : source " + srcid + " : " + imagefile;
			if (sandbox != null && sandbox.isReloading()) throw new IllegalStateException(message);
			if (Boolean.getBoolean("beatoraja.skin.validate")) Logger.getGlobal().warning(message);
		}
	}

	protected Object getSource(String srcid, Path p) {
		if(srcid == null) {
			return null;
		}
		
		final SourceData data = sourceMap.get(srcid);
		if(data == null) {
			return null;
		}
		
		if(data.loaded) {
			return data.data;
		}
		final File imagefile = resolveSourceFile(data, p);
		if (imagefile.exists()) {
			boolean isMovie = false;
			 final String lowerName = imagefile.getName().toLowerCase(Locale.ROOT);
			 for (String mov : VideoFormat.getAllExtensions()) {
				 if (lowerName.endsWith("." + mov)) {
					 try {
					 	SkinSourceMovie mm = new SkinSourceMovie(imagefile.getAbsolutePath());
					 	data.data = mm;
						registerResource(mm);
					 	isMovie = true;
					 	break;
					 } catch (Throwable e) {
						Logger.getGlobal().warning("BGAファイル読み込み失敗。" + e.getMessage());
					 	e.printStackTrace();
					 }
				 }
			 }

			if (!isMovie) {
				data.data = getTexture(imagefile.getPath());
				registerResource((Texture) data.data);
			}
		}
		checkSource(data, p, srcid, imagefile);
		data.loaded = true;
		
		return data.data;
	}

	private Texture getTexture(String path) {
		awaitPrefetch(path);
		return getTexture(path, usecim);
	}
}
