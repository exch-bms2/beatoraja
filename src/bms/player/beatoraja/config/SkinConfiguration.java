package bms.player.beatoraja.config;

import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.MainState;
import static bms.player.beatoraja.skin.SkinProperty.*;

import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.SkinOffset;
import com.badlogic.gdx.utils.IntMap;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.property.StringWriter;
import bms.player.beatoraja.skin.lr2.LR2SkinHeaderLoader;
import bms.player.beatoraja.skin.lua.LuaSkinLoader;
import bms.player.beatoraja.preview.PreviewContext;
import bms.player.beatoraja.preview.PreviewGuard;
import bms.player.beatoraja.preview.PreviewSandbox;
import bms.player.beatoraja.preview.PreviewStates;
import bms.player.beatoraja.MainStateType;
import bms.player.beatoraja.config.skin.SkinConfigurationSkin;
import bms.player.beatoraja.input.keyboard.ControlKeys;

import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * スキンコンフィグ
 * 
 * @author excln
 */
public class SkinConfiguration extends MainState {

	private SkinConfigurationSkin skin;
	private SkinType type;
	private PlaySide side = PlaySide.P1;

	public PlaySide getPlaySide() { return side; }
	private SkinConfig config;
	private List<SkinHeader> allSkins;
	private List<SkinHeader> availableSkins;
	private int selectedSkinIndex;
	private SkinHeader selectedSkinHeader;
	private List<CustomItemBase> customOptions;
	private int customOptionOffset;
	private int customOptionOffsetMax;
	private Skin selectedSkin;
	private SkinOffset[] selectedSkinOffsets;
	private SkinOffset[] previewOffsets;
	/** デモ画面でプレビューしているときの環境。デモ画面がない種別では null */
	private PreviewContext previewContext;
	/** プレビューを最後に操作した時刻(System.nanoTime)。操作していなければ Long.MIN_VALUE */
	private long previewControlledAt = Long.MIN_VALUE;
	/** previewContext を読み込んだときの種別とスキンのパス。同じスキンの読み直しかどうかを見る */
	private String previewKey;
	private final PreviewWatcher watcher = new PreviewWatcher();
	/** プレビューのシーク幅(ms) */
	public static final long PREVIEW_SEEK_MILLIS = 5000;
	/** 従来方式のプレビューの仮想ファイルと遮断記録。プレビューを読み込むたびに作り直す */
	private PreviewSandbox legacySandbox = new PreviewSandbox();
	private PlayerConfig player;

	public SkinConfiguration(GameContext main, PlayerConfig player) {
		super(main, MainStateType.SKINCONFIG);
		this.player = player;
	}

	public void create() {
		loadSkin(SkinType.SKIN_SELECT);
		skin = (SkinConfigurationSkin) getSkin();
		loadAllSkins();
		changeSkinType(SkinType.getSkinTypeById(skin.getDefaultSkinType()));
	}

	@Override
	public void shutdown() {
		watcher.close();
		setSelectedSkin(null);
	}

	public void render() {
		if (watcher.changed()) hotReload();

		if (!getSkin().isTextInputActive() && main.getInputProcessor().isControlKeyPressed(ControlKeys.ESCAPE)) {
			main.saveConfig();
			main.changeState(MainStateType.MUSICSELECT);
		}
	}

	public void input() {
		BMSPlayerInputProcessor input = main.getInputProcessor();
		if (getSkin().isTextInputActive()) {
			input.resetScroll();
			return;
		}
		if (player.isIndependentPlaySides() && PlaySide.supports(type)
				&& input.isActivated(KeyboardShortcut.SWITCH_SKIN_SIDE)) {
			changeSkinType(type, side.other());
		}
		if (input.isActivated(KeyboardShortcut.PREVIEW_RELOAD)) hotReload();
		if (previewContext != null) {
			if (input.isActivated(KeyboardShortcut.PREVIEW_RESTART)) {
				restartPreview();
			}
			if (input.isActivated(KeyboardShortcut.PREVIEW_PAUSE)) {
				togglePreviewPause();
			}
			if (input.isActivated(KeyboardShortcut.PREVIEW_SEEK_BACK)) {
				seekPreview(-PREVIEW_SEEK_MILLIS);
			}
			if (input.isActivated(KeyboardShortcut.PREVIEW_SEEK_FORWARD)) {
				seekPreview(PREVIEW_SEEK_MILLIS);
			}
			if (input.isActivated(KeyboardShortcut.PREVIEW_SCENARIO)) {
				changePreviewScenario(1);
			}
		}
		int mov = -input.getScroll();
		input.resetScroll();
		if (mov != 0 && customOptions != null) {
			customOptionOffset = Math.max(0, Math.min(customOptionOffsetMax, customOptionOffset + mov));
		}
	}
	
	public SkinType getSkinType() {
		return type;
	}

	public float getSkinSelectPosition() {
		return customOptionOffsetMax > 0 ? (float) customOptionOffset / customOptionOffsetMax : 0;
	}
	
	public void setSkinSelectPosition(float value) {
		if (value >= 0 && value <= 1) {
			customOptionOffset = (int) (customOptionOffsetMax * value);
		}
	}

	public String getCategoryName(int index) {
		if (customOptions != null && index + customOptionOffset < customOptions.size()) {
			return customOptions.get(index + customOptionOffset).getCategoryName();
		}
		return "";		
	}
	
	public String getDisplayValue(int index) {
		if (customOptions != null && index + customOptionOffset < customOptions.size()) {
			return customOptions.get(index + customOptionOffset).getDisplayValue();
		}
		return "";		
	}
	
	public SkinHeader getSelectedSkinHeader() {
		return selectedSkinHeader;
	}

	public Skin getSelectedSkin() {
		return selectedSkin;
	}

	public void executeEvent(int id, int arg1, int arg2) {
		switch (id) {
		case BUTTON_CHANGE_SKIN:
			changeSkin(arg1);
			break;
		default:
			if (SkinPropertyMapper.isSkinCustomizeButton(id)) {
				int index = SkinPropertyMapper.getSkinCustomizeIndex(id) + customOptionOffset;
				if (customOptions != null && index < customOptions.size()) {
					CustomItemBase item = customOptions.get(index);
					if (arg1 >= 0) {
						if (item.getvalue() < item.getMax()) {
							item.setValue(item.getvalue() + 1);
						} else {
							item.setValue(item.getMin());
						}
					} else {
						if (item.getvalue() > item.getMin()) {
							item.setValue(item.getvalue() - 1);
						} else {
							item.setValue(item.getMax());
						}
					}
				}
			} else if (SkinPropertyMapper.isSkinSelectTypeId(id)) {
				SkinType t = SkinPropertyMapper.getSkinSelectType(id);
				changeSkinType(t);
			} else {
				super.executeEvent(id, arg1, arg2);
			}
		}
	}

	private void changeSkinType(SkinType type) {
		changeSkinType(type, side);
	}

	private void changeSkinType(SkinType type, PlaySide requestedSide) {
		saveSkinHistory();
		this.type = type != null ? type : SkinType.PLAY_7KEYS;
		side = player.isIndependentPlaySides() && PlaySide.supports(this.type) ? requestedSide : PlaySide.P1;
		this.config = player.getSkinConfig(this.type, side);
		availableSkins = new ArrayList<>();
		for (SkinHeader header : allSkins) {
			if (header.getSkinType() == this.type) {
				availableSkins.add(header);
			}
		}
		if (config != null && this.config.getPath() != null && !config.getPath().isEmpty()) {
			int index = -1;
			for (int i = 0; i < availableSkins.size(); i++) {
				SkinHeader header = availableSkins.get(i);
				if (header != null && header.getPath().equals(Paths.get(config.getPath()))) {
					index = i;
				}
			}
			selectSkin(index);
		} else {
			selectSkin(-1);
		}
	}

	public void changeSkin(int direction) {
		setOtherSkin(direction >= 0 ? 1 : -1);
	}

	private void setOtherSkin(int indexDiff) {
		if (availableSkins.isEmpty()) {
			Logger.getGlobal().warning("利用可能なスキンがありません");
			return;
		}

		if (config == null) {
			config = new SkinConfig();
			player.setSkinConfig(type, side, config);
		} else {
			saveSkinHistory();
		}

		int index = selectedSkinIndex < 0 ? 0 : (selectedSkinIndex + indexDiff + availableSkins.size()) % availableSkins.size();
		config.setPath(availableSkins.get(index).getPath().toString());
		config.setProperties(new SkinConfig.Property());
		for (SkinConfig saved : player.getSkinHistory(side)) {
			if (SkinCatalog.samePath(saved.getPath(), config.getPath())) {
				config.setProperties(saved.getProperties().candidateFor(null));
				config.getProperties().setPendingSelection(saved.getProperties().getPendingSelection());
				break;
			}
		}
		selectSkin(index);
	}

	private void selectSkin(int index) {
		watcher.close();
		selectedSkinIndex = index;
		if (index >= 0) {
			selectedSkinHeader = availableSkins.get(selectedSkinIndex);
			refreshOptions();
			loadSelectedSkinPreview();
			if (Boolean.getBoolean("beatoraja.skin.watch") && canReload()) watcher.watch(Path.of(config.getPath()));
		} else {
			selectedSkinHeader = null;
			customOptions = null;
			customOptionOffset = customOptionOffsetMax = 0;
			setSelectedSkin(null);
		}
	}

	private void refreshOptions() {
		customOptions = new ArrayList<>();
		customOptionOffset = 0;
		if (config.getProperties() == null) {
			config.setProperties(new SkinConfig.Property());
		}
		try {
			selectedSkinHeader.settings().restore(config.getProperties());
			updateCustomOptions();
			updateCustomFiles();
			updateCustomOffsets();
			updateCustomNumbers();
			var settings = selectedSkinHeader.settings();
			for (var item : settings.items()) if (settings.visible(config.getProperties(),item.visibleWhen))
				customOptions.add(new SettingItem(item));
			for (var preset : settings.presets()) if (settings.visible(config.getProperties(),preset.visibleWhen))
				customOptions.add(new PresetItem(preset));
		} catch (RuntimeException e) {
			// 選択肢のない設定やファイル名として扱えない指定など。読めた項目だけを出す。 / Broken skin settings: keep the items read so far.
			Logger.getGlobal().warning("スキンの設定項目を読み込めませんでした : " + config.getPath() + " : " + e);
		}
		customOptionOffsetMax = Math.max(0, customOptions.size() - (skin == null ? 6 : skin.getCustomPropertyCount()));
	}

	private void settingsChanged() {
		if (selectedSkinHeader == null) return;
		if (selectedSkinHeader.settings().enabled()) {
			int previous = customOptionOffset;
			refreshOptions();
			customOptionOffset = Math.min(previous,customOptionOffsetMax);
		}
		reloadSelectedSkinPreview();
	}

	private boolean visible(SkinHeader.CustomItem item, CustomItemBase row) {
		row.label = item.label;
		return selectedSkinHeader.settings().visible(config.getProperties(),item.visibleWhen);
	}

	private void saveSkinHistory() {
		if(config != null && config.getPath() != null) {
			int index = -1;
			var saved = player.getSkinHistory(side);
			for (int i = 0; i < saved.length; i++) {
				if (SkinCatalog.samePath(saved[i].getPath(), config.getPath())) {
					index = i;
					break;
				}
			}

			SkinConfig sc = new SkinConfig();
			sc.setPath(config.getPath());
			sc.setProperties(config.getProperties());
			if (index >= 0) {
				saved[index] = sc;
			} else {
				SkinConfig[] history = Arrays.copyOf(saved, saved.length + 1);
				history[history.length - 1] = sc;
				player.setSkinHistory(side, history);
			}
		}
	}

	private void updateCustomOptions() {
		for (SkinHeader.CustomOption option : selectedSkinHeader.getCustomOptions()) {
			int selection = -1;
			for(SkinConfig.Option o : config.getProperties().getOption()) {
				if (o.name.equals(option.name)) {
					int i = o.value;
					if(i != OPTION_RANDOM_VALUE) {
						for (int j = 0; j < option.option.length; j++) {
							if (option.option[j] == i) {
								selection = j;
								break;
							}
						}
					} else {
						selection = option.option.length;
					}
					break;
				}
			}
			if (selection < 0) {
				if (option.def != null) {
					for (int j = 0; j < option.option.length; j++) {
						if (option.contents[j].equals(option.def)) {
							selection = j;
							break;
						}
					}
				}
				if (selection < 0) {
					selection = 0;
				}
				setCustomOption(option.name, option.option[selection]);
			}
			String[] contentsAddedRandom = new String[option.contents.length + 1];
			for(int i = 0; i < option.contents.length; i++) {
				contentsAddedRandom[i] = option.contents[i];
			}
			contentsAddedRandom[option.contents.length] = "Random";
			int[] optionAddedRandom = new int[option.option.length + 1];
			for(int i = 0; i < option.option.length; i++) {
				optionAddedRandom[i] = option.option[i];
			}
			optionAddedRandom[option.option.length] = OPTION_RANDOM_VALUE;

			CustomOptionItem item = new CustomOptionItem(option.name, contentsAddedRandom, optionAddedRandom, selection);
			if (visible(option,item)) customOptions.add(item);
		}
	}

	private void updateCustomFiles() {
		for (SkinHeader.CustomFile file : selectedSkinHeader.getCustomFiles()) {
			String name = file.path.substring(file.path.lastIndexOf('/') + 1);
			if(file.path.contains("|")) {
				if(file.path.length() > file.path.lastIndexOf('|') + 1) {
					name = file.path.substring(file.path.lastIndexOf('/') + 1, file.path.indexOf('|')) + file.path.substring(file.path.lastIndexOf('|') + 1);
				} else {
					name = file.path.substring(file.path.lastIndexOf('/') + 1, file.path.indexOf('|'));
				}
			}
			final Path dirpath = Paths.get(file.path.substring(0, file.path.lastIndexOf('/')));
			if (!Files.exists(dirpath)) {
				continue;
			}
			try (DirectoryStream<Path> paths = Files.newDirectoryStream(dirpath,
					"{" + name.toLowerCase(Locale.ROOT) + "," + name.toUpperCase(Locale.ROOT) + "}")) {

				List<String> items = new ArrayList<>();
				for (Path path : paths) {
					items.add(path.getFileName().toString());
				}
				items.add("Random");
				String selection = null;
				for(SkinConfig.FilePath f : config.getProperties().getFile()) {
					if(f.name.equals(file.name)) {
						selection = f.path;
						break;
					}
				}
				// Older skins also saved only the suffix after a wildcard prefix.
				if (selection != null && !items.contains(selection)) {
					int wildcard = name.lastIndexOf('*');
					String legacy = wildcard >= 0 && !selection.regionMatches(true, 0, name, 0, wildcard)
							? name.substring(0, wildcard) + selection : selection;
					selection = items.contains(legacy) ? legacy : null;
					if (selection != null) setFilePath(file.name, selection);
				}
				if (selection == null && file.def != null) {
					// デフォルト値のファイル名またはそれに拡張子を付けたものが存在すれば使用する
					for (String item : items) {
						if (item.equalsIgnoreCase(file.def)) {
							selection = item;
							break;
						}
						int point = item.lastIndexOf('.');
						if (point != -1 && item.substring(0, point).equalsIgnoreCase(file.def)) {
							selection = item;
							break;
						}
					}
					setFilePath(file.name, selection);
				}
				if (selection == null) {
					selection = items.get(0);
					setFilePath(file.name, selection);
				}
				CustomFileItem item = new CustomFileItem(file.name, items, selection);
				if (visible(file,item)) customOptions.add(item);
			} catch (IOException e) {
				e.printStackTrace();
			}
		}
	}

	private void updateCustomOffsets() {
		for (SkinHeader.CustomOffset option : selectedSkinHeader.getCustomOffsets()) {
			final String[] values = {"x","y","w","h","r","a"};
			boolean[] b = new boolean[] { option.x, option.y, option.w, option.h, option.r, option.a };
			SkinConfig.Offset ofs = null;
			for(SkinConfig.Offset o : config.getProperties().getOffset()) {
				if(o.name.equals(option.name)) {
					ofs = o;
					break;
				}
			}
			if (ofs == null) {
				int length = config.getProperties().getOffset().length;
				SkinConfig.Offset[] offsets = Arrays.copyOf(config.getProperties().getOffset(), length + 1);
				offsets[length] = new SkinConfig.Offset();
				offsets[length].name = option.name;
				ofs = offsets[length];
				config.getProperties().setOffset(offsets);
			}
			int[] v = new int[] { ofs.x, ofs.y, ofs.w, ofs.h, ofs.r, ofs.a };
			for(int i = 0; i < 6; i++) {
				if(b[i]) {
					CustomOffsetItem item = new CustomOffsetItem(option.name, values[i], i, -9999, 9999, v[i]);
					if (visible(option,item)) {
						item.label += " - " + values[i];
						customOptions.add(item);
					}
				}
			}
		}
	}

	private void updateCustomNumbers() {
		for (SkinHeader.CustomNumber number : selectedSkinHeader.getCustomNumbers()) {
			int value = number.def;
			boolean stored = false;
			for (SkinConfig.NumberValue n : config.getProperties().getNumber()) {
				if (n.name.equals(number.name)) {
					value = number.clamp(n.value);
					stored = true;
					break;
				}
			}
			if (!stored) {
				setCustomNumber(number.name, value);
			}
			var item = new CustomNumberItem(number.name, number.min, number.max, value);
			if (visible(number,item)) customOptions.add(item);
		}
	}

	private void setCustomNumber(String name, int value) {
		for (SkinConfig.NumberValue number : config.getProperties().getNumber()) {
			if (number.name.equals(name)) {
				number.value = value;
				return;
			}
		}
		// 既存のコンフィグデータに存在しない場合
		int length = config.getProperties().getNumber().length;
		SkinConfig.NumberValue[] numbers = Arrays.copyOf(config.getProperties().getNumber(), length + 1);
		numbers[length] = new SkinConfig.NumberValue();
		numbers[length].name = name;
		numbers[length].value = value;
		config.getProperties().setNumber(numbers);
	}

	private void setCustomOption(String name, int value) {
		String choice = null;
		if (selectedSkinHeader != null) for (var o : selectedSkinHeader.getCustomOptions())
			if (name.equals(o.name)) choice = o.choice(value);
		for (SkinConfig.Option option : config.getProperties().getOption()) {
			if (option.name.equals(name)) {
				option.value = value;
				option.choice = choice;
				return;
			}
		}
		// 既存のコンフィグデータに存在しない場合
		int length = config.getProperties().getOption().length;
		SkinConfig.Option[] options = Arrays.copyOf(config.getProperties().getOption(), length + 1);
		options[length] = new SkinConfig.Option();
		options[length].name = name;
		options[length].value = value;
		options[length].choice = choice;
		config.getProperties().setOption(options);
	}

	private void setFilePath(String name, String path) {
		for (SkinConfig.FilePath f : config.getProperties().getFile()) {
			if(f.name.equals(name)) {
				f.path = path;
				return;
			}
		}
		// 既存のコンフィグデータに存在しない場合
		int length = config.getProperties().getFile().length;
		SkinConfig.FilePath[] paths = Arrays.copyOf(config.getProperties().getFile(), length + 1);
		paths[length] = new SkinConfig.FilePath();
		paths[length].name = name;
		paths[length].path = path;
		config.getProperties().setFile(paths);
	}

	private void setCustomOffset(String name, int kind, int value) {
		for(SkinConfig.Offset offset : config.getProperties().getOffset()) {
			if(offset.name.equals(name)) {
				setOffset(offset, kind, value);
				return;
			}
		}
		// 既存のコンフィグデータに存在しない場合
		int length = config.getProperties().getOffset().length;
		SkinConfig.Offset[] offsets = Arrays.copyOf(config.getProperties().getOffset(), length + 1);
		offsets[length] = new SkinConfig.Offset();
		offsets[length].name = name;
		setOffset(offsets[length], kind, value);
		config.getProperties().setOffset(offsets);
	}

	private void setOffset(SkinConfig.Offset offset, int kind, int value) {
		switch (kind) {
		case 0:
			offset.x = value;
			break;
		case 1:
			offset.y = value;
			break;
		case 2:
			offset.w = value;
			break;
		case 3:
			offset.h = value;
			break;
		case 4:
			offset.r = value;
			break;
		case 5:
			offset.a = value;
			break;
		}
	}

	private boolean canReload() {
		return selectedSkinHeader != null && config != null && PreviewStates.supports(type)
				&& (config.getPath().endsWith(".json") || config.getPath().endsWith(".luaskin"));
	}

	public void hotReload() {
		if (!canReload()) return;
		loadSelectedSkinPreview(true);
	}

	private void loadSelectedSkinPreview() {
		loadSelectedSkinPreview(false);
	}

	private void loadSelectedSkinPreview(boolean reload) {
		// リザルト画面はスコアなどがないと表示できないので、デモ画面がなければプレビューしない
		if (selectedSkinHeader == null || config == null || type == SkinType.SKIN_SELECT
				|| ((type == SkinType.RESULT || type == SkinType.COURSE_RESULT) && !PreviewStates.supports(type))) {
			setSelectedSkin(null);
			return;
		}

		SkinConfig previewConfig = new SkinConfig(config.getPath());
		previewConfig.setProperties(config.getProperties());
		previewConfig.validate();
		Skin preview = null;
		try {
			IntMap<SkinConfig.Offset> offsets = new IntMap<>();
			for (var custom : selectedSkinHeader.getCustomOffsets()) {
				for (var saved : previewConfig.getProperties().getOffset()) {
					if (custom.name.equals(saved.name)) offsets.put(custom.id, saved);
				}
			}
			if (PreviewStates.supports(type)) {
				// 種別ごとのデモ画面の上で、Timer=0 から動かす
				final PreviewContext context = new PreviewContext(main, offsets);
				try {
					final Skin loaded = context.load(main, type, previewConfig, reload);
					if (loaded != null) {
						// 同じ種別の読み直し(オプション・オフセットの変更)では、シナリオ・時刻・一時停止を引き継ぐ
						final PreviewContext previous = previewContext;
						final String key = type + ":" + config.getPath();
						if (previous != null && key.equals(previewKey)) {
							if (previous.scenario() != 0) {
								context.setScenario(previous.scenario());
							}
							final long time = previous.time();
							if (time > 0) {
								context.seek(time);
							}
							context.setPaused(previous.isPaused());
						}
						if (reload) {
							int index = allSkins == null ? -1 : allSkins.indexOf(selectedSkinHeader);
							if (index >= 0) allSkins.set(index, loaded.header);
							selectedSkinHeader = loaded.header;
							availableSkins.set(selectedSkinIndex, loaded.header);
							refreshOptions();
						}
						previewKey = key;
						setSelectedSkin(loaded, context);
						return;
					}
				} catch (Throwable e) {
					Logger.getGlobal().warning("スキンプレビューの読み込みに失敗しました : " + e.getMessage());
				}
				context.dispose();
				if (reload) {
					reloadFailed();
					return;
				}
				setSelectedSkin(null);
				return;
			}
			legacySandbox = new PreviewSandbox();
			final Skin loaded = withPreviewOffsets(createPreviewOffsets(offsets),
					() -> SkinLoader.load(this, type, previewConfig));
			if (loaded != null) withPreviewOffsets(loaded, () -> loaded.prepare(this));
			preview = loaded;
		} catch (Throwable e) {
			Logger.getGlobal().warning(config.getPath() + " : " + e);
			if (reload) {
				reloadFailed();
				return;
			}
			preview = null;
		}
		setSelectedSkin(preview);
	}

	private void reloadFailed() {
		String message = "Skin reload failed: " + config.getPath();
		Logger.getGlobal().warning(message);
		if (main.getMessageRenderer() != null) main.getMessageRenderer().addMessage(message, 4000, com.badlogic.gdx.graphics.Color.RED, 1);
	}

	private void reloadSelectedSkinPreview() {
		if (selectedSkinHeader != null) {
			loadSelectedSkinPreview();
		}
	}

	private void setSelectedSkin(Skin skin) {
		setSelectedSkin(skin, null);
	}

	private void setSelectedSkin(Skin skin, PreviewContext context) {
		if (previewContext != null) {
			// デモ画面のスキンは環境ごと破棄する
			previewContext.dispose();
			previewContext = null;
		} else if (selectedSkin != null) {
			selectedSkin.dispose();
		}
		selectedSkin = skin;
		previewContext = context;
		selectedSkinOffsets = skin != null ? createPreviewOffsets(skin.getOffset()) : null;
	}

	/** プレビューを Timer=0 から、台本も最初からやり直す */
	public void restartPreview() {
		if (previewContext != null) {
			previewContext.rewind();
			previewControlled();
		}
	}

	/** プレビューを一時停止する・再開する */
	public void togglePreviewPause() {
		if (previewContext != null) {
			previewContext.setPaused(!previewContext.isPaused());
			previewControlled();
		}
	}

	/** プレビューを前後に移動する(ms) */
	public void seekPreview(long millis) {
		if (previewContext != null) {
			previewContext.seek(millis);
			previewControlled();
		}
	}

	/**
	 * プレビューのシナリオを切り替える(クリア / 失敗など)。シナリオがなければ最初からやり直す
	 *
	 * @param direction 0以上で次、負で前のシナリオ
	 */
	public void changePreviewScenario(int direction) {
		if (previewContext != null) {
			final int count = previewContext.scenarios().size();
			if (count > 1) {
				previewContext.setScenario(Math.floorMod(previewContext.scenario() + (direction >= 0 ? 1 : -1), count));
			} else {
				previewContext.rewind();
			}
			previewControlled();
		}
	}

	private void previewControlled() {
		previewControlledAt = System.nanoTime();
	}

	/** プレビューを最後に操作してからの時間(ms)。操作していなければ Long.MAX_VALUE */
	public long millisSincePreviewControl() {
		return previewControlledAt == Long.MIN_VALUE ? Long.MAX_VALUE
				: (System.nanoTime() - previewControlledAt) / 1_000_000L;
	}

	/** 選択中スキンをデモ画面で動かしているときの環境。従来方式のプレビューなら null */
	public PreviewContext getPreviewContext() {
		return previewContext;
	}

	@Override
	protected SkinOffset resolveOffsetValue(int id) {
		return previewOffsets != null && id >= 0 && id < previewOffsets.length
				? previewOffsets[id] : super.resolveOffsetValue(id);
	}

	// Preview offsets are isolated from the settings screen, including during Lua callbacks.
	void withPreviewOffsets(Skin preview, Runnable action) {
		withPreviewOffsets(preview == selectedSkin ? selectedSkinOffsets : createPreviewOffsets(preview.getOffset()), () -> {
			action.run();
			return null;
		});
	}

	private <T> T withPreviewOffsets(SkinOffset[] offsets, Supplier<T> action) {
		SkinOffset[] previous = previewOffsets;
		previewOffsets = offsets;
		// 従来方式でも、プレビュー中のスキンは本体に副作用を及ぼさない(Lua の io は仮想ファイル)
		try { return PreviewGuard.call(legacySandbox, action); }
		finally { previewOffsets = previous; }
	}

	private SkinOffset[] createPreviewOffsets(IntMap<SkinConfig.Offset> offsets) {
		return PreviewContext.createOffsets(offsets);
	}

	private void loadAllSkins() {
		loadAllSkins(Paths.get("skin"));
	}

	void loadAllSkins(Path root) {
		allSkins = new ArrayList<SkinHeader>();
		List<Path> skinPaths = new ArrayList<>();
		scanSkins(root, skinPaths);
		for (Path path : skinPaths) {
			String pathString = path.toString().toLowerCase(Locale.ROOT);
			if (pathString.endsWith(".json")) {
				JSONSkinLoader loader = new JSONSkinLoader();
				SkinHeader header = loader.loadHeader(path);
				if (header != null) {
					allSkins.add(header);
				}
			} else if (pathString.endsWith(".luaskin")) {
				LuaSkinLoader loader = LuaSkinLoader.sandboxed(path);
				SkinHeader header = loader.loadHeader(path);
				if (header != null) {
					allSkins.add(header);
				}
			} else {
				LR2SkinHeaderLoader loader = new LR2SkinHeaderLoader(main.getConfig());
				try {
					SkinHeader header = loader.loadSkin(path, null);
					allSkins.add(header);
					// 7/14key skinは5/10keyにも、7key battle skinは5key battleにも加える
					if(header.getType() == SkinHeader.TYPE_LR2SKIN &&
							(header.getSkinType() == SkinType.PLAY_7KEYS || header.getSkinType() == SkinType.PLAY_14KEYS
							|| header.getSkinType() == SkinType.PLAY_7KEYS_BATTLE)) {
						header = loader.loadSkin(path, null);

						if(header.getSkinType() == SkinType.PLAY_7KEYS && !header.getName().toLowerCase(Locale.ROOT).contains("7key")) {
							header.setName(header.getName() + " (7KEYS) ");
						} else if(header.getSkinType() == SkinType.PLAY_14KEYS && !header.getName().toLowerCase(Locale.ROOT).contains("14key")) {
							header.setName(header.getName() + " (14KEYS) ");
						} else if(header.getSkinType() == SkinType.PLAY_7KEYS_BATTLE && !header.getName().toLowerCase(Locale.ROOT).contains("7key")) {
							header.setName(header.getName() + " (7KEYS BATTLE) ");
						}
						header.setSkinType(switch (header.getSkinType()) {
							case PLAY_7KEYS -> SkinType.PLAY_5KEYS;
							case PLAY_7KEYS_BATTLE -> SkinType.PLAY_5KEYS_BATTLE;
							default -> SkinType.PLAY_10KEYS;
						});
						allSkins.add(header);
					}

				} catch (IOException | RuntimeException e) {
					// 壊れたスキンが 1 つあっても、ほかのスキンは一覧に出す。 / One broken skin must not hide the others.
					Logger.getGlobal().warning("スキンのヘッダーを読めません: " + path + " : " + e);
				}
			}
		}
	}

	private void scanSkins(Path path, List<Path> paths) {
		if (Files.isSymbolicLink(path)) {
			return;
		}
		if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
			try (Stream<Path> sub = Files.list(path)) {
				sub.forEach((Path t) -> {
					scanSkins(t, paths);
				});
			} catch (IOException e) {
			}
		} else if (path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".lr2skin")
				|| path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".luaskin")
				|| path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")) {
			paths.add(path);
		}
	}

	@Override
	public void dispose() {
		watcher.close();
		super.dispose();
	}

	private abstract static class CustomItemBase {
		protected final String categoryName;
		String label;
		protected final int min;
		protected final int max;
		protected int value;
		protected String displayValue;

		public CustomItemBase(String categoryName, int count) {
			this.categoryName = categoryName;
			min = 0;
			max = count - 1;
		}

		public CustomItemBase(String categoryName, int min, int max) {
			this.categoryName = categoryName;
			this.min = min;
			this.max = max;
		}

		public String getCategoryName() {
			return label == null ? categoryName : label;
		}

		public int getMin() {
			return min;
		}

		public int getMax() {
			return max;
		}

		public int getvalue() {
			return value;
		}

		public String getDisplayValue() {
			return displayValue;
		}

		public abstract void setValue(int value);
	}

	private final class PresetItem extends CustomItemBase {
		private final JsonSkin.Preset preset;

		PresetItem(JsonSkin.Preset preset) {
			super(preset.name,1);
			this.preset = preset;
			displayValue = "適用";
		}

		public void setValue(int ignored) {
			selectedSkinHeader.settings().apply(config.getProperties(),preset);
			settingsChanged();
		}
	}

	/** Bind the visible row once, so an edit never lands on a different setting after scrolling. */
	public static StringWriter settingWriter(int index) {
		return new StringWriter() {
			@Override public void set(MainState state, String value) {
				StringWriter writer = bind(state);
				if (writer != null) writer.set(state, value);
			}

			@Override public StringWriter bind(MainState state) {
				if (!(state instanceof SkinConfiguration view) || view.customOptions == null) return null;
				int i = view.customOptionOffset + index;
				if (i < 0 || i >= view.customOptions.size()
						|| !(view.customOptions.get(i) instanceof SettingItem row)) return null;
				var header = view.selectedSkinHeader;
				var target = view.config;
				return (current, value) -> {
					if (current == view && view.config == target && view.selectedSkinHeader == header)
						row.commit(value);
				};
			}
		};
	}

	private static final String[] PALETTE = {"#E9B98F", "#92D9CC", "#94BEFF", "#D5A8FF", "#FF9696", "#FFFFFF"};

	private final class SettingItem extends CustomItemBase {
		private final JsonSkin.Setting item;

		SettingItem(JsonSkin.Setting item) {
			super(item.name, "color".equals(item.type) ? PALETTE.length : 1);
			this.item = item;
			displayValue = selectedSkinHeader.settings().read(config.getProperties(), item.id);
			for (int i = 0; i <= max; i++)
				if (PALETTE[i].equalsIgnoreCase(displayValue)) value = i;
		}

		@Override public void setValue(int index) {
			if ("color".equals(item.type)) commit(PALETTE[index]);
		}

		private void commit(String text) {
			if (!SkinSettings.valid(item, text)) {
				main.getMessageRenderer().addMessage("Use #RRGGBB or #RRGGBBAA", 3000, com.badlogic.gdx.graphics.Color.RED, 1);
				return;
			}
			config.getProperties().putSetting(item.id, text);
			settingsChanged();
		}
	}

	private class CustomOptionItem extends CustomItemBase {
		String[] values;
		int[] options;

		public CustomOptionItem(String name, String[] items, int[] options, int index) {
			super(name, items.length);
			this.values = items;
			this.options = options;
			this.value = index;
			this.displayValue = values[index];
		}

		public void setValue(int i) {
			value = i;
			displayValue = values[value];
			setCustomOption(categoryName, options[value]);
			settingsChanged();
		}
	}

	private class CustomFileItem extends CustomItemBase {
		List<String> displayValues;
		List<String> actualValues;

		public CustomFileItem(String name, List<String> paths, String selection) {
			super(name, paths.size());
			actualValues = paths;
			displayValues = new ArrayList<String>();
			int i=0;
			for (String path : paths) {
				int point = path.lastIndexOf('.');
				if (point >= 0) {
					displayValues.add(path.substring(0, point));
				} else {
					displayValues.add(path);
				}
				if (path.equals(selection)) {
					this.value = i;
					this.displayValue = displayValues.get(i);
				}
				i++;
			}
		}

		public void setValue(int i) {
			value = i;
			displayValue = displayValues.get(value);
			setFilePath(categoryName, actualValues.get(value));
			reloadSelectedSkinPreview();
		}
	}

	private class CustomOffsetItem extends CustomItemBase {
		String offsetName;
		int kind;

		public CustomOffsetItem(String offsetName, String kindName, int kind, int min, int max, int selection) {
			super(offsetName + " - " + kindName, min, max);
			this.offsetName = offsetName;
			this.kind = kind;
			this.value = selection;
			this.displayValue = String.valueOf(this.value);
		}

		public void setValue(int i) {
			value = i;
			displayValue = String.valueOf(value);
			setCustomOffset(offsetName, kind, value);
			reloadSelectedSkinPreview();
		}
	}

	private class CustomNumberItem extends CustomItemBase {

		public CustomNumberItem(String name, int min, int max, int selection) {
			super(name, min, max);
			this.value = selection;
			this.displayValue = String.valueOf(selection);
		}

		public void setValue(int i) {
			value = i;
			displayValue = String.valueOf(value);
			setCustomNumber(categoryName, value);
			settingsChanged();
		}
	}
}
