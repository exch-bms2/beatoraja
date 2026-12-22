package bms.player.beatoraja.launcher;

import java.io.IOException;
import java.net.URL;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Stream;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.SkinHeader.*;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.lr2.LR2SkinHeaderLoader;
import bms.player.beatoraja.skin.lua.LuaSkinLoader;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import static bms.player.beatoraja.skin.SkinProperty.*;

/**
 * スキンコンフィグ
 *
 * @author exch
 */
public class SkinConfigurationView implements Initializable {

	@FXML
	private ComboBox<SkinSlot> skintypeSelector;
	@FXML
	private ComboBox<SkinHeader> skinheaderSelector;
	@FXML
	private ScrollPane skinconfig;

	private PlayerConfig player;
	private SkinType mode = null;
	private PlaySide side = PlaySide.P1;
	private boolean updating;

	private record SkinSlot(SkinType type, PlaySide side) {
		@Override public String toString() { return type.getName() + (side == PlaySide.P2 ? " (2P)" : ""); }
	}

	private void updateSlots(boolean independent) {
		var slots = new ArrayList<SkinSlot>();
		for (var type : SkinType.values()) {
			slots.add(new SkinSlot(type, PlaySide.P1));
			if (independent && PlaySide.supports(type)) slots.add(new SkinSlot(type, PlaySide.P2));
		}
		skintypeSelector.getItems().setAll(slots);
	}

	/**
	 * 検出されたスキン定義ファイル
	 */
	private List<SkinHeader> skinheader = new ArrayList<SkinHeader>();

	private SkinHeader selected = null;
	private Map<CustomOption, ComboBox<String>> optionbox = new HashMap<CustomOption, ComboBox<String>>();
	private Map<CustomFile, ComboBox<String>> filebox = new HashMap<CustomFile, ComboBox<String>>();
	private Map<CustomOffset, Spinner<Integer>[]> offsetbox = new HashMap<CustomOffset, Spinner<Integer>[]>();
	private Map<CustomNumber, Spinner<Integer>> numberbox = new HashMap<CustomNumber, Spinner<Integer>>();
	private ComboBox<Integer> notesOffsetCenter;
	private final Map<String, Control> settingControls = new LinkedHashMap<>();

	private void collectSettings(SkinConfig.Property property) {
		settingControls.forEach((id, control) -> {
			String value = control instanceof ColorPicker picker
					? "#" + picker.getValue().toString().substring(2).toUpperCase(Locale.ROOT)
					: ((TextField) control).getText();
			property.putSetting(id,value);
		});
	}

	@Override
	public void initialize(URL location, ResourceBundle resources) {
		updateSlots(false);

		skinheaderSelector.setCellFactory((param) -> new SkinListCell());
		skinheaderSelector.setButtonCell(new SkinListCell());
	}

	public SkinHeader getSelectedHeader() {
		return selected;
	}

	public SkinConfig.Property getProperty() {
		SkinConfig.Property property = new SkinConfig.Property();
		property.setNoteAdjustment(noteAdjustment);
		property.setPendingSelection(pendingSelection);

		List<SkinConfig.Option> options = new ArrayList<>();
		for (CustomOption option : selected.getCustomOptions()) {
			if (optionbox.get(option) != null) {
				int index = optionbox.get(option).getSelectionModel().getSelectedIndex();
				SkinConfig.Option o = new SkinConfig.Option();
				o.name = option.name;
				if(index != optionbox.get(option).getItems().size() - 1) {
					o.value = option.option[index];
					o.choice = option.choice(o.value);
				} else {
					o.value = OPTION_RANDOM_VALUE;
				}
				options.add(o);
			}
		}
		property.setOption(options.toArray(new SkinConfig.Option[options.size()]));

		List<SkinConfig.FilePath> files = new ArrayList<>();
		for (CustomFile file : selected.getCustomFiles()) {
			if (filebox.get(file) != null) {
				SkinConfig.FilePath o = new SkinConfig.FilePath();
				o.name = file.name;
				o.path = filebox.get(file).getValue();
				files.add(o);
			}
		}
		property.setFile(files.toArray(new SkinConfig.FilePath[files.size()]));

		List<SkinConfig.Offset> offsets = new ArrayList<>();
		for (CustomOffset offset : selected.getCustomOffsets()) {
			if (offsetbox.get(offset) != null) {
				SkinConfig.Offset o = new SkinConfig.Offset();
				Spinner<Integer>[] spinner = offsetbox.get(offset);
				int[] values = new int[spinner.length];
				for(int i = 0;i < values.length;i++) {
					spinner[i].getValueFactory()
					.setValue(spinner[i].getValueFactory().getConverter().fromString(spinner[i].getEditor().getText()));
					values[i] = spinner[i].getValue();
				}
				o.name = offset.name;
				o.x = spinner[0].getValue();
				o.y = spinner[1].getValue();
				o.w = spinner[2].getValue();
				o.h = spinner[3].getValue();
				o.r = spinner[4].getValue();
				o.a = spinner[5].getValue();
				offsets.add(o);
			}
		}
		property.setOffset(offsets.toArray(new SkinConfig.Offset[offsets.size()]));

		List<SkinConfig.NumberValue> numbers = new ArrayList<>();
		for (CustomNumber number : selected.getCustomNumbers()) {
			Spinner<Integer> spinner = numberbox.get(number);
			if (spinner != null) {
				spinner.getValueFactory()
				.setValue(spinner.getValueFactory().getConverter().fromString(spinner.getEditor().getText()));
				SkinConfig.NumberValue n = new SkinConfig.NumberValue();
				n.name = number.name;
				n.value = number.clamp(spinner.getValue());
				numbers.add(n);
			}
		}
		property.setNumber(numbers.toArray(new SkinConfig.NumberValue[numbers.size()]));
		if (notesOffsetCenter != null && notesOffsetCenter.getValue() != null) {
			property.setNotesOffsetCenter(notesOffsetCenter.getValue());
		}

		collectSettings(property);
		return property;
	}

	public SkinHeader[] getSkinHeader(SkinType mode) {
		List<SkinHeader> result = new ArrayList<SkinHeader>();
		for (SkinHeader header : skinheader) {
			if (header.getSkinType() == mode) {
				result.add(header);
			}
		}
		return result.toArray(new SkinHeader[result.size()]);
	}
	
    @FXML
	public void changeSkinType() {
		var slot = skintypeSelector.getValue();
		if (updating || player == null || slot == null) return;
		commit();
		updateSkinType(slot);
	}
    
	public void updateSkinType(SkinType type) {
		updateSkinType(new SkinSlot(type, PlaySide.P1));
	}

	private void updateSkinType(SkinSlot slot) {
		updating = true;
		try {
			mode = slot.type();
			side = slot.side();
			skinheaderSelector.getItems().setAll(getSkinHeader(mode));
			var configured = player.getSkinConfig(mode, side);
			var header = configured == null ? null : skinheaderSelector.getItems().stream()
					.filter(item -> SkinCatalog.samePath(item.getPath().toString(), configured.getPath())).findFirst().orElse(null);
			skinheaderSelector.setValue(header);
			skinconfig.setContent(create(header, configured == null ? null : configured.getProperties()));
		} finally { updating = false; }
	}
    
    @FXML
	public void commitSkinType() {
		if(player == null) {
			return;
		}
		
		if (selected != null) {
			SkinConfig skin = new SkinConfig(selected.getPath().toString());
			skin.setProperties(getProperty());
			player.setSkinConfig(mode == null ? selected.getSkinType() : mode, side, skin);
		}
	}
    
    public void update(Config config) {
		List<Path> skinpaths = new ArrayList<Path>();
		scan(Paths.get(config.getSkinpath()), skinpaths);
		for (Path path : skinpaths) {
			String pathString = path.toString().toLowerCase(Locale.ROOT);
			if (pathString.endsWith(".json")) {
				JSONSkinLoader loader = new JSONSkinLoader();
				SkinHeader header = loader.loadHeader(path);
				if (header != null) {
					skinheader.add(header);
				}
			} else if (pathString.endsWith(".luaskin")) {
				LuaSkinLoader loader = new LuaSkinLoader();
				SkinHeader header = loader.loadHeader(path);
				if (header != null) {
					skinheader.add(header);
				}
			} else {
				LR2SkinHeaderLoader loader = new LR2SkinHeaderLoader(config);
				try {
					SkinHeader header = loader.loadSkin(path, null);
					// System.out.println(path.toString() + " : " +
					// header.getName()
					// + " - " + header.getMode());
					skinheader.add(header);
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
						skinheader.add(header);
					}

				} catch (IOException | RuntimeException e) {
					// 壊れたスキンが 1 つあっても、ほかのスキンは一覧に出す。 / One broken skin must not hide the others.
					Logger.getGlobal().warning("スキンのヘッダーを読めません: " + path + " : " + e);
				}
			}
		}
    }
    
	private void scan(Path p, final List<Path> paths) {
		if (Files.isSymbolicLink(p)) {
			return;
		}
		if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
			try (Stream<Path> sub = Files.list(p)) {
				sub.forEach(t -> scan(t, paths));
			} catch (IOException e) {
			}
		} else if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".lr2skin")
				|| p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".luaskin")
				|| p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")) {
			paths.add(p);
		}
	}

    public void update(PlayerConfig player) {
    	this.player = player;
		updating = true;
		try {
			updateSlots(player.isIndependentPlaySides());
			skintypeSelector.setValue(new SkinSlot(SkinType.PLAY_7KEYS, PlaySide.P1));
		} finally { updating = false; }
		updateSkinType(SkinType.PLAY_7KEYS);
    }

    public void commit() {
    	commitSkinType();
    	commitSkinHeader();
    }
    
    @FXML
	public void changeSkinHeader() {
		if (updating) return;
    	commitSkinHeader();
		updateSkinHeader(skinheaderSelector.getValue());
	}
    
    public void updateSkinHeader(SkinHeader header) {
		// historyからconfig抽出
		SkinConfig.Property property = null;
		if(header != null) {
			for(SkinConfig skinc : player.getSkinHistory(side)) {
				if(SkinCatalog.samePath(skinc.getPath(), header.getPath().toString())) {
					property = skinc.getProperties();
					break;
				}
			}
		}
		skinconfig.setContent(create(header, property));
    	
    }
    
    public void commitSkinHeader() {
		// history保存
		if(selected != null) {
			SkinConfig.Property property = getProperty();
			int index = -1;
			var saved = player.getSkinHistory(side);
			for(int i = 0;i < saved.length;i++) {
				if(SkinCatalog.samePath(saved[i].getPath(), selected.getPath().toString())) {
					index = i;
					break;
				}
			}

			SkinConfig sc = new SkinConfig();
			sc.setPath(selected.getPath().toString());
			sc.setProperties(property);
			if(index >= 0) {
				saved[index] = sc;
			} else {
				SkinConfig[] history = Arrays.copyOf(saved, saved.length + 1);
				history[history.length - 1] = sc;
				player.setSkinHistory(side, history);
			}
		}
    }

	private int[] noteAdjustment;
	private SkinConfig.Selection pendingSelection;

	private VBox create(SkinHeader header, SkinConfig.Property property) {
		selected = header;
		notesOffsetCenter = null;
		noteAdjustment = property == null ? null : property.getNoteAdjustment();
		pendingSelection = property == null ? null : property.getPendingSelection();
		if (header == null) {
			return null;
		}
		if(property == null) {
			property = new SkinConfig.Property();
		}
		header.settings().restore(property);
		settingControls.clear();
		Map<javafx.scene.Node,Map<String,String>> conditions = new LinkedHashMap<>();
		VBox main = new VBox();
		
		List items = new ArrayList();
		List<CustomItem> otheritems = new ArrayList<CustomItem>();
		otheritems.addAll(Arrays.asList(header.getCustomOptions()));
		otheritems.addAll(Arrays.asList(header.getCustomFiles()));
		otheritems.addAll(Arrays.asList(header.getCustomOffsets()));
		otheritems.addAll(Arrays.asList(header.getCustomNumbers()));
		
		// カテゴリー処理
		for(CustomCategory category : header.getCustomCategories()) {
			items.add(category.name);
			for(Object item : category.items) {
				items.add(item);
				otheritems.remove(item);
			}
			items.add("");
		}
		
		if(items.size() > 0 && otheritems.size() > 0) {
			items.add("Other");			
		}
		items.addAll(otheritems);
		
		optionbox.clear();
		filebox.clear();
		offsetbox.clear();
		numberbox.clear();
		
		for(Object item : items) {
			int firstRow = main.getChildren().size();
			if(item instanceof CustomOption) {
				// Option項目生成
				final CustomOption option = (CustomOption) item;
				HBox hbox = new HBox();
				ComboBox<String> combo = new ComboBox<String>();
				combo.getItems().setAll(option.contents);
				combo.getItems().add("Random");
				combo.getSelectionModel().select(0);
				int selection = -1;
				for(SkinConfig.Option o : property.getOption()) {
					if (o.name.equals(option.name)) {
						int i = o.value;
						if(i != OPTION_RANDOM_VALUE) {
							for(int index = 0;index < option.option.length;index++) {
								if(option.option[index] == i) {
									selection = index;
									break;
								}
							}
						} else {
							selection = combo.getItems().size() - 1;
						}
						break;
					}
				}
				if (selection < 0 && option.def != null) {
					for (int index = 0; index < option.option.length; index++) {
						if (option.contents[index].equals(option.def)) {
							selection = index;
						}
					}
				}
				if (selection >= 0) {
					combo.getSelectionModel().select(selection);
				}

				Label label = new Label(option.label);
				label.setMinWidth(250.0);
				hbox.getChildren().addAll(label, combo);
				optionbox.put(option, combo);
				main.getChildren().add(hbox);
			}
			if(item instanceof CustomFile file) {
				// File項目生成
				String name = file.path.substring(file.path.lastIndexOf('/') + 1);
				if(file.path.contains("|")) {
					if(file.path.length() > file.path.lastIndexOf('|') + 1) {
						name = file.path.substring(file.path.lastIndexOf('/') + 1, file.path.indexOf('|')) + file.path.substring(file.path.lastIndexOf('|') + 1);
					} else {
						name = file.path.substring(file.path.lastIndexOf('/') + 1, file.path.indexOf('|'));
					}
				}
				
				final int slashindex = file.path.lastIndexOf('/');
				final Path dirpath = slashindex != -1 ? Paths.get(file.path.substring(0, slashindex)) : Paths.get(file.path);
				if (!Files.exists(dirpath)) {
					continue;
				}
				try (DirectoryStream<Path> paths = Files.newDirectoryStream(dirpath,
						"{" + name.toLowerCase(Locale.ROOT) + "," + name.toUpperCase(Locale.ROOT) + "}")) {
					HBox hbox = new HBox();
					ComboBox<String> combo = new ComboBox<String>();
					for (Path p : paths) {
						combo.getItems().add(p.getFileName().toString());
					}
					combo.getItems().add("Random");

					String selection = null;
					for(SkinConfig.FilePath f : property.getFile()) {
						if(f.name.equals(file.name)) {
							selection = f.path;
							break;
						}
					}
					if (selection == null && file.def != null) {
						// デフォルト値のファイル名またはそれに拡張子を付けたものが存在すれば使用する
						for (String filename : combo.getItems()) {
							if (filename.equalsIgnoreCase(file.def)) {
								selection = filename;
								break;
							}
							int point = filename.lastIndexOf('.');
							if (point != -1 && filename.substring(0, point).equalsIgnoreCase(file.def)) {
								selection = filename;
								break;
							}
						}
					}
					if (selection != null) {
						combo.setValue(selection);
					} else {
						combo.getSelectionModel().select(0);
					}

					Label label = new Label(file.label);
					label.setMinWidth(250.0);
					hbox.getChildren().addAll(label, combo);
					filebox.put(file, combo);
					main.getChildren().add(hbox);
				} catch (IOException e) {
					e.printStackTrace();
				}
			}
			if(item instanceof CustomOffset option) {
				// Offset項目生成
				final String[] values = {"x","y","w","h","r","a"};
				HBox hbox = new HBox();
				Label label = new Label(option.label);
				label.setMinWidth(250.0);
				hbox.getChildren().add(label);

				final boolean[] b = {option.x, option.y, option.w, option.h, option.r, option.a};
				SkinConfig.Offset offset = null;
				for(SkinConfig.Offset o : property.getOffset()) {
					if(o.name.equals(option.name)) {
						offset = o;
						break;
					}
				}
				final int[] v = offset != null ? new int[]{offset.x, offset.y, offset.w, offset.h, offset.r, offset.a} : new int[values.length];

				Spinner<Integer>[] spinner = new Spinner[values.length];
				for(int i = 0;i < spinner.length;i++) {
					spinner[i] = new NumericSpinner();
					spinner[i].setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(-9999,9999,v[i],1));
					spinner[i].setPrefWidth(80);
					spinner[i].setEditable(true);
					if(b[i]) {
						hbox.getChildren().addAll(new Label(values[i]), spinner[i]);					
					}
				}
				offsetbox.put(option, spinner);
				main.getChildren().add(hbox);
				if (header.getSkinType() != null && header.getSkinType().isPlay()
						&& option.id == OFFSET_NOTES_1P && notesOffsetCenter == null) {
					notesOffsetCenter = new ComboBox<>();
					notesOffsetCenter.getItems().addAll(0, 2, 5, 8);
					notesOffsetCenter.setConverter(new StringConverter<>() {
						@Override public String toString(Integer value) {
							return value == null ? "Skin default" : switch (value) {
								case 2 -> "2 (Bottom)";
								case 5 -> "5 (Center)";
								case 8 -> "8 (Top)";
								default -> "Skin default";
							};
						}
						@Override public Integer fromString(String value) {
							throw new UnsupportedOperationException("Selection only");
						}
					});
					notesOffsetCenter.setValue(property.getNotesOffsetCenter());
					notesOffsetCenter.setPrefWidth(200);
					Label centerLabel = new Label("Notes Offset Center");
					centerLabel.setMinWidth(250);
					main.getChildren().add(new HBox(centerLabel, notesOffsetCenter));
				}
			}
			if(item instanceof CustomNumber number) {
				// Number項目生成
				int value = number.def;
				for(SkinConfig.NumberValue n : property.getNumber()) {
					if(n.name.equals(number.name)) {
						value = number.clamp(n.value);
						break;
					}
				}
				Spinner<Integer> spinner = new NumericSpinner();
				spinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(number.min, number.max, value, 1));
				spinner.setPrefWidth(100);
				spinner.setEditable(true);
				Label label = new Label(number.label);
				label.setMinWidth(250.0);
				numberbox.put(number, spinner);
				main.getChildren().add(new HBox(label, spinner));
			}
			if(item instanceof String) {
				HBox hbox = new HBox();
				Label label = new Label(item.toString());
				label.setStyle("-fx-font-size: " + (item.toString().length() > 0 ? 20 : 8) +"px;  -fx-text-fill: #0088ff; -fx-label-padding: 0 0 10px 20px;" );
				hbox.getChildren().add(label);
				main.getChildren().add(hbox);
			}
			if (item instanceof CustomItem custom && custom.visibleWhen != null)
				for (int i = firstRow; i < main.getChildren().size(); i++)
					conditions.put(main.getChildren().get(i),custom.visibleWhen);
		}

		for (var item : header.settings().items()) {
			String value = header.settings().read(property,item.id);
			Control editor = "color".equals(item.type) ? new ColorPicker(javafx.scene.paint.Color.web(value)) : new TextField(value);
			settingControls.put(item.id,editor);
			var label = new Label(item.name);
			label.setMinWidth(250);
			var row = new HBox(label,editor);
			main.getChildren().add(row);
			if (item.visibleWhen != null) conditions.put(row,item.visibleWhen);
		}
		for (var preset : header.settings().presets()) {
			var button = new Button(preset.name);
			button.setOnAction(event -> {
				var draft = getProperty();
				header.settings().apply(draft,preset);
				skinconfig.setContent(create(header,draft));
			});
			main.getChildren().add(button);
			if (preset.visibleWhen != null) conditions.put(button,preset.visibleWhen);
		}
		if (!conditions.isEmpty()) {
			// Keep hidden controls alive so toggling a condition never drops user values.
			Runnable refresh = () -> {
				var snapshot = new SkinConfig.Property();
				collectSettings(snapshot);
				snapshot.setOption(optionbox.entrySet().stream().map(e -> {
					var item = e.getKey();
					int index = e.getValue().getSelectionModel().getSelectedIndex();
					var entry = new SkinConfig.Option();
					entry.name = item.name;
					entry.value = index < 0 || index >= item.option.length ? OPTION_RANDOM_VALUE : item.option[index];
					return entry;
				}).toArray(SkinConfig.Option[]::new));
				snapshot.setNumber(numberbox.entrySet().stream().map(e -> {
					var entry = new SkinConfig.NumberValue();
					entry.name = e.getKey().name;
					entry.value = e.getValue().getValue();
					return entry;
				}).toArray(SkinConfig.NumberValue[]::new));
				conditions.forEach((row,when) -> {
					boolean visible = header.settings().visible(snapshot,when);
					row.setVisible(visible);
					row.setManaged(visible);
				});
			};
			optionbox.values().forEach(box -> box.getSelectionModel().selectedIndexProperty().addListener(o -> refresh.run()));
			numberbox.values().forEach(box -> box.valueProperty().addListener(o -> refresh.run()));
			for (var control : settingControls.values()) {
				if (control instanceof ColorPicker picker) picker.valueProperty().addListener(o -> refresh.run());
				else ((TextField)control).textProperty().addListener(o -> refresh.run());
			}
			refresh.run();
		}
		return main;
	}
	
	static class SkinListCell extends ListCell<SkinHeader> {

		@Override
		protected void updateItem(SkinHeader arg0, boolean arg1) {
			super.updateItem(arg0, arg1);
			setText(arg0 != null ? arg0.getName() + (arg0.getType() == SkinHeader.TYPE_BEATORJASKIN ? "" : " (LR2 Skin)") : "");
		}
	}
}
