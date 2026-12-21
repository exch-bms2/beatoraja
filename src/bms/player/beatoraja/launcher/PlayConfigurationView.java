package bms.player.beatoraja.launcher;

import bms.player.beatoraja.external.DesktopActions;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.*;
import java.text.MessageFormat;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

import bms.player.beatoraja.external.ScoreDataImporter;

import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.pattern.RandomLuck;
import bms.player.beatoraja.download.DownloaderManifest;
import bms.player.beatoraja.input.controller.ControllerBackend;
import bms.player.beatoraja.play.JudgeAlgorithm;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.play.TargetProperty;
import bms.player.beatoraja.song.*;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.*;
import javafx.stage.FileChooser.ExtensionFilter;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * Beatorajaの設定ダイアログ
 *
 * @author exch
 */
public class PlayConfigurationView implements Initializable {
	private static final int LN_GUIDE_SE_END = 0;
	private static final int LN_GUIDE_SE_START = 1;


	// TODO スキンプレビュー機能

	@FXML
	private Hyperlink newversion;

	@FXML
	private VBox root;
	@FXML
	private HBox playerPanel;
	@FXML
	private Tab videoTab;
	@FXML
	private Tab audioTab;
	@FXML
	private Tab resourceTab;
	@FXML
	private Tab inputTab;
	@FXML
	private ComboBox<ControllerBackend> controllerBackend;
	@FXML
	private CheckBox imeBridgeEnabled;
	@FXML
	private Tab skinTab;
	@FXML
	private Tab musicselectTab;
	@FXML
	private Tab optionTab;
	@FXML
	private Tab otherTab;
	@FXML
	private Tab irTab;
	@FXML
	private Tab courseTab;
	@FXML
	private HBox controlPanel;
	@FXML
	private Button updateDatabaseButton;
	@FXML
	private Button rebuildDatabaseButton;
	@FXML
	private HBox songUpdatePanel;
	@FXML
	private ProgressBar songUpdateProgress;
	@FXML
	private Label songUpdateStatus;
	@FXML
	private Button songUpdateCancel;

	@FXML
	private ComboBox<String> players;
	@FXML
	private TextField playername;

	@FXML
	private ComboBox<PlayMode> playconfig;
	@FXML
	private VBox secondaryScoringRules;
	@FXML private ComboBox<SecondaryScoringRule> primaryScoringRule;
	private boolean updatingPrimaryScoring;
	private final Map<SecondaryScoringRule, CheckBox> secondaryScoringChecks = new LinkedHashMap<>();
	/**
	 * ハイスピード
	 */
	@FXML
	private Spinner<Double> hispeed;

	@FXML
	private GridPane lr2configuration;
	@FXML
	private GridPane lr2configurationassist;
	@FXML
	private ComboBox<Integer> fixhispeed;
	@FXML
	private Spinner<Integer> gvalue;
	@FXML
	private CheckBox enableConstant;
	@FXML
	private Spinner<Integer> constFadeinTime;
	@FXML
	private Spinner<Double> hispeedmargin;
	@FXML
	private CheckBox hispeedautoadjust;
	@FXML
	private CheckBox analogScratchHispeed;

	@FXML
	private ComboBox<Integer> scoreop;
	@FXML
	private ComboBox<Integer> scoreop2;
	@FXML
	private ComboBox<Integer> randomluck;
	@FXML
	private ComboBox<Integer> doubleop;
	@FXML
	private ComboBox<Integer> gaugeop;
	@FXML
	private ComboBox<Integer> lntype;
	@FXML
	private CheckBox enableLanecover;
	@FXML
	private Spinner<Integer> lanecover;
	@FXML
	private Spinner<Integer> lanecovermarginlow;
	@FXML
	private Spinner<Integer> lanecovermarginhigh;
	@FXML
	private Spinner<Integer> lanecoverswitchduration;
	@FXML
	private CheckBox enableLift;
	@FXML
	private Spinner<Integer> lift;
	@FXML
	private CheckBox enableHidden;
	@FXML
	private Spinner<Integer> hidden;

	@FXML
	private TextField bgmpath;
	@FXML
	private TextField soundpath;

	@FXML
	private NumericSpinner<Integer> notesdisplaytiming;
	@FXML
	private ComboBox<Integer> notesdisplaytimingautoadjust;
	@FXML
	private CheckBox bpmguide;
	@FXML
	private ComboBox<Integer> gaugeautoshift;
	@FXML
	private ComboBox<Integer> bottomshiftablegauge;
	@FXML
	private CheckBox customjudge;
	@FXML
	private Spinner<Integer> njudgepg;
	@FXML
	private Spinner<Integer> njudgegr;
	@FXML
	private Spinner<Integer> njudgegd;
	@FXML
	private Spinner<Integer> sjudgepg;
	@FXML
	private Spinner<Integer> sjudgegr;
	@FXML
	private Spinner<Integer> sjudgegd;
	@FXML
	private Spinner<Integer> longnotemargin;
	@FXML
	private ComboBox<Integer> minemode;
	@FXML
	private ComboBox<Integer> scrollmode;
	@FXML
	private ComboBox<Integer> longnotemode;
	@FXML
	private Slider longnoterate;
	@FXML
	private Spinner<Integer> hranthresholdbpm;
	@FXML
	private ComboBox<Integer> keymodeconvert;
	@FXML
	private ComboBox<Integer> doublemirrorscratch;
	@FXML
	private ComboBox<Integer> seventoninepattern;
	@FXML
	private ComboBox<Integer> seventoninetype;
	@FXML
	private Spinner<Integer> exitpressduration;
	@FXML
	private CheckBox chartpreview;
	@FXML
	private CheckBox guidese;
	@FXML
	private ComboBox<Integer> lnGuideSETiming;
	@FXML
	private CheckBox independentPlaySides;
	@FXML
	private CheckBox windowhold;
	@FXML
	private Spinner<Integer> extranotedepth;

	@FXML
	private CheckBox judgeregion;
	@FXML
	private CheckBox markprocessednote;
	@FXML
	private CheckBox showhiddennote;
	@FXML
	private ComboBox<String> target;

	@FXML
	private ComboBox<Integer> judgealgorithm;

    @FXML
	private ComboBox<Integer> autosavereplay1;
	@FXML
	private ComboBox<Integer> autosavereplay2;
	@FXML
	private ComboBox<Integer> autosavereplay3;
	@FXML
	private ComboBox<Integer> autosavereplay4;

    @FXML
    private CheckBox usecim;

	@FXML
	private CheckBox enableIpfs;
	@FXML
	private ComboBox<String> downloader;
	@FXML
	private Button openDownloader;
	/** 選択肢のダウンローダー（ID → マニフェスト） */
	private final Map<String, DownloaderManifest> downloaderManifests = new HashMap<>();

	@FXML
	private VBox skin;
	@FXML
	private VideoConfigurationView videoController;
	@FXML
	private AudioConfigurationView audioController;
	@FXML
	private InputConfigurationView inputController;
	@FXML
	private ResourceConfigurationView resourceController;
	@FXML
	private MusicSelectConfigurationView musicselectController;
	@FXML
	private ObsConfigurationView obsController;
	@FXML
	private DiscordConfigurationView discordWebhookController;
	@FXML
	private SkinConfigurationView skinController;
	@FXML
	private IRConfigurationView irController;
	@FXML
	private Button openTableEditorButton;
	private Stage tableEditorStage;

	private final SongUpdateQueue songUpdates = new SongUpdateQueue(this::songUpdateFinished);
	private Timeline songUpdateTimer;
	/** 更新の中断が済んだら行う処理。中断待ちでなければ null。 / Runs once a requested stop is done; null when none is pending. */
	private Runnable afterSongUpdate;
	@FXML
    private StreamEditorView streamController;

	private Config config;
	private PlayerConfig player;

	private MainLoader loader;

	private SongDatabaseAccessorResolver songDatabaseAccessorResolver;

	private boolean songUpdated = false;


	@FXML
	public CheckBox clipboardScreenshot;

	private String dbUpdateCheckDialogMessage;

	static void initComboBox(ComboBox<Integer> combo, final String[] values) {
		combo.setCellFactory((param) -> new OptionListCell(values));
		combo.setButtonCell(new OptionListCell(values));
		for (int i = 0; i < values.length; i++) {
			combo.getItems().add(i);
		}
	}

	void initSecondaryScoringRules(ResourceBundle resources) {
		primaryScoringRule.setConverter(new javafx.util.StringConverter<SecondaryScoringRule>() {
			@Override public String toString(SecondaryScoringRule rule) {
				return rule != null ? rule.displayName() : "";
			}
			@Override public SecondaryScoringRule fromString(String value) { return SecondaryScoringRule.byId(value); }
		});
		primaryScoringRule.getItems().add(SecondaryScoringRule.BEATORAJA);
		for (var rule : SecondaryScoringRule.values()) {
			if (rule == SecondaryScoringRule.BEATORAJA) continue;
			if (rule != SecondaryScoringRule.RAINDROP && rule != SecondaryScoringRule.BEMUSE)
				primaryScoringRule.getItems().add(rule);
			var check = new CheckBox(rule.displayName() + " (" + resources.getString("SECONDARY_SCORING_" + rule.name()) + ")");
			check.setId("secondaryScoring-" + rule.id());
			secondaryScoringChecks.put(rule, check);
			secondaryScoringRules.getChildren().add(check);
		}
		primaryScoringRule.setValue(SecondaryScoringRule.BEATORAJA);
		primaryScoringRule.valueProperty().addListener((observable, previous, selected) -> {
			if (!updatingPrimaryScoring && player != null && selected != null) {
				var mode = playconfig.getValue() != null ? Mode.valueOf(playconfig.getValue().name()) : Mode.BEAT_7K;
				player.setPrimaryScoringRule(mode, selected);
			}
			updateVisibleScoringRules();
		});
	}

	private void updateVisibleScoringRules() {
		secondaryScoringRules.getChildren().setAll(secondaryScoringChecks.entrySet().stream()
				.filter(entry -> entry.getKey() != primaryScoringRule.getValue()).map(Map.Entry::getValue).toList());
	}

	private void updatePrimaryScoring(PlayerConfig player) {
		updatingPrimaryScoring = true;
		try {
			var mode = playconfig.getValue() != null ? Mode.valueOf(playconfig.getValue().name()) : Mode.BEAT_7K;
			var rule = player.getPrimaryScoringRule(mode);
			if (!primaryScoringRule.getItems().contains(rule)) {
				// Older profiles could select timing-only comparisons as the primary rule.
				// Keep their effective beatoraja rule and preserve the separate comparison choices.
				rule = SecondaryScoringRule.BEATORAJA;
				player.setPrimaryScoringRule(mode, rule);
			}
			primaryScoringRule.setValue(rule);
			updateVisibleScoringRules();
		} finally { updatingPrimaryScoring = false; }
	}

	void updateSecondaryScoring(PlayerConfig player) {
		updatePrimaryScoring(player);
		var enabled = Set.of(player.getSecondaryScoringRuleIds());
		secondaryScoringChecks.forEach((rule, check) -> check.setSelected(enabled.contains(rule.id())));
	}

	void commitSecondaryScoring(PlayerConfig player) {
		var rules = new LinkedHashSet<>(Arrays.asList(player.getSecondaryScoringRuleIds()));
		secondaryScoringChecks.forEach((rule, check) -> {
			if (check.isSelected()) rules.add(rule.id());
			else rules.remove(rule.id());
		});
		player.setSecondaryScoringRuleIds(rules.toArray(String[]::new));
	}

	public void initialize(URL arg0, ResourceBundle arg1) {
		downloader.valueProperty().addListener((observable, oldValue, newValue) -> updateOpenDownloader());
		initSecondaryScoringRules(arg1);
		controllerBackend.getItems().setAll(ControllerBackend.values());
		final long t = System.currentTimeMillis();
		lr2configuration.setHgap(25);
		lr2configuration.setVgap(4);
		lr2configurationassist.setHgap(25);
		lr2configurationassist.setVgap(4);


		String[] scoreOptions = new String[] { "OFF", "MIRROR", "RANDOM", "R-RANDOM", "S-RANDOM", "SPIRAL", "H-RANDOM",
				"ALL-SCR", "RANDOM-EX", "S-RANDOM-EX" };
		initComboBox(scoreop, scoreOptions);
		initComboBox(scoreop2, scoreOptions);
		initComboBox(randomluck, Arrays.stream(RandomLuck.values())
				.map(luck -> arg1.getString("RANDOM_LUCK_" + luck.name())).toArray(String[]::new));
		initComboBox(doubleop, new String[] { "OFF", "FLIP" });
		initComboBox(keymodeconvert, new String[] { "OFF", "7 to 9", "DOUBLE MIRROR", "BATTLE" });
		initComboBox(doublemirrorscratch, new String[] { arg1.getString("DOUBLE_MIRROR_SCRATCH_MANUAL"), arg1.getString("DOUBLE_MIRROR_SCRATCH_AUTO") });
		// 皿位置は 1〜6。コンボボックスの項目番号 = 皿位置 - 1
		initComboBox(seventoninepattern, new String[] { "SC1KEY2~8", "SC1KEY3~9", "SC2KEY3~9", "SC8KEY1~7", "SC9KEY1~7", "SC9KEY2~8" });
		String[] seventoninestring = new String[]{arg1.getString("SEVEN_TO_NINE_OFF"),arg1.getString("SEVEN_TO_NINE_NO_MASHING"),arg1.getString("SEVEN_TO_NINE_ALTERNATION")};
		initComboBox(seventoninetype, seventoninestring);
		initComboBox(gaugeop, new String[] { "ASSIST EASY", "EASY", "NORMAL", "HARD", "EX-HARD", "HAZARD" });
		initComboBox(fixhispeed, new String[] { "OFF", "START BPM", "MAX BPM", "MAIN BPM", "MIN BPM" });
		initComboBox(notesdisplaytimingautoadjust, new String[] { "OFF", arg1.getString("AUTOADJUST_FAST"),
				arg1.getString("AUTOADJUST_STANDARD"), arg1.getString("AUTOADJUST_SLOW"), arg1.getString("AUTOADJUST_SONG") });
		playconfig.getItems().setAll(PlayMode.values());
		initComboBox(lntype, new String[] { "LONG NOTE", "CHARGE NOTE", "HELL CHARGE NOTE" });
		initComboBox(gaugeautoshift, new String[] { "NONE", "CONTINUE", "SURVIVAL TO GROOVE","BEST CLEAR","SELECT TO UNDER" });
		initComboBox(bottomshiftablegauge, new String[] { "ASSIST EASY", "EASY", "NORMAL" });
		initComboBox(minemode, new String[] { "OFF", "REMOVE", "ADD RANDOM", "ADD NEAR", "ADD ALL" });
		initComboBox(scrollmode, new String[] { "OFF", "REMOVE", "ADD" });
		initComboBox(longnotemode, new String[] { "OFF", "REMOVE", "ADD LN", "ADD CN", "ADD HCN", "ADD ALL" });
		initComboBox(lnGuideSETiming, new String[] { arg1.getString("LN_GUIDE_SE_END"), arg1.getString("LN_GUIDE_SE_START") });
		lnGuideSETiming.disableProperty().bind(guidese.selectedProperty().not());

		initComboBox(judgealgorithm, new String[] { arg1.getString("JUDGEALG_LR2"), arg1.getString("JUDGEALG_AC"), arg1.getString("JUDGEALG_BOTTOM_PRIORITY") });
		String[] autosaves = new String[]{arg1.getString("NONE"),arg1.getString("BETTER_SCORE"),arg1.getString("BETTER_OR_SAME_SCORE"),arg1.getString("BETTER_MISSCOUNT")
				,arg1.getString("BETTER_OR_SAME_MISSCOUNT"),arg1.getString("BETTER_COMBO"),arg1.getString("BETTER_OR_SAME_COMBO"),
				arg1.getString("BETTER_LAMP"),arg1.getString("BETTER_OR_SAME_LAMP"),arg1.getString("BETTER_ALL"),arg1.getString("ALWAYS")};
		initComboBox(autosavereplay1, autosaves);
		initComboBox(autosavereplay2, autosaves);
		initComboBox(autosavereplay3, autosaves);
		initComboBox(autosavereplay4, autosaves);

		notesdisplaytiming.setValueFactoryValues(PlayerConfig.JUDGETIMING_MIN, PlayerConfig.JUDGETIMING_MAX, 0, 1);
		resourceController.init(this);

		dbUpdateCheckDialogMessage = arg1.getString("UPDATE_DATABASE_MESSAGE");

		checkNewVersion();
		Logger.getGlobal().info("初期化時間(ms) : " + (System.currentTimeMillis() - t));
	}

	private void checkNewVersion() {
		Runnable newVersionCheckRunnable = () -> {
			final String message = MainLoader.getVersionChecker().getMessage();
			final String downloadURL = MainLoader.getVersionChecker().getDownloadURL();
			Platform.runLater(() -> {
				newversion.setText(message);
				if(downloadURL != null) {
					newversion.setOnAction(new EventHandler<ActionEvent>() {

						@Override
						public void handle(ActionEvent event) {
							DesktopActions.openUri(downloadURL);
						}
					});
				}
			});
		};

		new Thread(newVersionCheckRunnable).start();
	}

	public void setBMSInformationLoader(MainLoader loader) {
		this.loader = loader;
	}

	public void setSongDatabaseAccessorResolver(SongDatabaseAccessorResolver songDatabaseAccessorResolver) {
		this.songDatabaseAccessorResolver = songDatabaseAccessorResolver;
	}

	/**
	 * ダイアログの項目を更新する
	 */
	/** downloader/ 配下のダウンローダーを選択肢にする。空文字列は「使用しない」 */
	void updateDownloaders(Config config) {
		final Map<String, String> names = new HashMap<>();
		final List<String> ids = new ArrayList<>();
		ids.add("");
		downloaderManifests.clear();
		for (DownloaderManifest manifest : DownloaderManifest.discover(DownloaderManifest.DEFAULT_ROOT)) {
			ids.add(manifest.id);
			names.put(manifest.id, manifest.toString());
			downloaderManifests.put(manifest.id, manifest);
		}
		if (!config.getDownloader().isEmpty() && !ids.contains(config.getDownloader())) {
			ids.add(config.getDownloader());
		}
		downloader.setConverter(new StringConverter<String>() {
			@Override
			public String toString(String id) {
				if (id == null || id.isEmpty()) {
					return "-";
				}
				return names.getOrDefault(id, id + " (not found)");
			}

			@Override
			public String fromString(String string) {
				return string;
			}
		});
		downloader.getItems().setAll(ids);
		downloader.setValue(config.getDownloader());
		updateOpenDownloader();
	}

	/** 選択中のダウンローダーに画面があるときだけ「開く」を押せるようにする */
	private void updateOpenDownloader() {
		openDownloader.setDisable(selectedDownloaderGui().isEmpty());
	}

	private Optional<List<String>> selectedDownloaderGui() {
		DownloaderManifest manifest = downloaderManifests.get(downloader.getValue());
		return manifest == null ? Optional.empty() : manifest.guiCommand();
	}

	/**
	 * 選択中のダウンローダーの画面を、マニフェストの {@code gui} で起動する。
	 * 終了は待たない。作業ディレクトリはダウンローダーのディレクトリ。
	 */
	@FXML
	public void openDownloaderGui() {
		DownloaderManifest manifest = downloaderManifests.get(downloader.getValue());
		Optional<List<String>> gui = selectedDownloaderGui();
		if (manifest == null || gui.isEmpty()) {
			return;
		}
		try {
			Process process = new ProcessBuilder(gui.get()).directory(manifest.directory.toFile())
					.redirectOutput(ProcessBuilder.Redirect.DISCARD)
					.redirectError(ProcessBuilder.Redirect.DISCARD).start();
			Logger.getGlobal().info("ダウンローダーの画面を起動しました: " + manifest);
			process.onExit().thenAccept(p -> {
				if (p.exitValue() != 0) {
					Logger.getGlobal().warning("ダウンローダーの画面が終了コード " + p.exitValue() + " で終了しました: " + manifest);
				}
			});
		} catch (IOException e) {
			Logger.getGlobal().log(Level.WARNING, "ダウンローダーの画面を起動できません: " + manifest, e);
			new Alert(Alert.AlertType.ERROR, ResourceBundle.getBundle("resources.UIResources").getString("OPEN_DOWNLOADER_FAILED")
					+ "\n" + manifest + "\n" + e.getMessage(), ButtonType.OK).showAndWait();
		}
	}

	public void update(Config config) {
		this.config = config;
		controllerBackend.setValue(config.getControllerBackend());
		imeBridgeEnabled.setSelected(config.isImeBridgeEnabled());

		players.getItems().setAll(PlayerConfig.readAllPlayerID(config.getPlayerpath()));
		videoController.update(config);
		audioController.update(config.getAudioConfig());
		musicselectController.update(config);
		obsController.update(config);
		discordWebhookController.update(config);

		bgmpath.setText(config.getBgmpath());
		soundpath.setText(config.getSoundpath());

		resourceController.update(config);

		skinController.update(config);
        // int b = Boolean.valueOf(config.getJKOC()).compareTo(false);

        usecim.setSelected(config.isCacheSkinImage());
        clipboardScreenshot.setSelected(config.isSetClipboardWhenScreenshot());

		enableIpfs.setSelected(config.isEnableIpfs());
		updateDownloaders(config);

		if(players.getItems().contains(config.getPlayername())) {
			players.setValue(config.getPlayername());
		} else {
			players.getSelectionModel().select(0);
		}
		updatePlayer();

	}

	@FXML
	private void changeControllerBackend() {
		ControllerBackend selected = controllerBackend.getValue();
		if (config == null || selected == null || selected == config.getControllerBackend()) return;
		if (player != null) inputController.commit();
		config.setControllerBackend(selected);
		if (player != null) {
			player.selectControllerBackend(selected);
			inputController.refreshMode();
		}
	}

	public void changePlayer() {
		commitPlayer();
		updatePlayer();
	}

	@FXML
	private void openTableEditor() {
		if (tableEditorStage != null && tableEditorStage.isShowing()) {
			tableEditorStage.toFront();
			return;
		}
		try {
			tableEditorStage = TableEditorView.open(Paths.get(config.getTablepath(), LocalTableFile.FILE_NAME),
					new TableChartLookup(config.getSongpath()));
		} catch (IOException | RuntimeException e) {
			Logger.getGlobal().log(Level.WARNING, "Cannot open local table editor", e);
			new Alert(Alert.AlertType.ERROR, "Could not open the local table.", ButtonType.OK).showAndWait();
		}
	}

	public void addPlayer() {
		String[] ids = PlayerConfig.readAllPlayerID(config.getPlayerpath());
		for(int i = 1;i < 1000;i++) {
			String playerid = "player" + i;
			boolean b = true;
			for(String id : ids) {
				if(playerid.equals(id)) {
					b =false;
					break;
				}
			}
			if(b) {
				PlayerConfig.create(config.getPlayerpath(), playerid);
				players.getItems().add(playerid);
				break;
			}
		}
	}

	public void updatePlayer() {
		player = PlayerConfig.readPlayerConfig(config.getPlayerpath(), players.getValue(), config.getControllerBackend());
		playername.setText(player.getName());
		independentPlaySides.setSelected(player.isIndependentPlaySides());
		updateSecondaryScoring(player);

		videoController.updatePlayer(player);
		musicselectController.updatePlayer(player);

		scoreop.getSelectionModel().select(player.getRandom());
		scoreop2.getSelectionModel().select(player.getRandom2());
		randomluck.getSelectionModel().select(player.getRandomLuck());
		doubleop.getSelectionModel().select(player.getDoubleoption());
		keymodeconvert.getSelectionModel().select(player.getKeyModeConvert());
		doublemirrorscratch.getSelectionModel().select(player.getDoubleMirrorScratch());
		seventoninepattern.getSelectionModel().select(player.getSevenToNinePattern() - 1);
		seventoninetype.getSelectionModel().select(player.getSevenToNineType());
		exitpressduration.getValueFactory().setValue(player.getExitPressDuration());
		chartpreview.setSelected(player.isChartPreview());
		guidese.setSelected(player.isGuideSE());
		lnGuideSETiming.getSelectionModel().select(player.isGuideSEAtLNStart() ? LN_GUIDE_SE_START : LN_GUIDE_SE_END);
		windowhold.setSelected(player.isWindowHold());
		gaugeop.getSelectionModel().select(player.getGauge());
		lntype.getSelectionModel().select(player.getLnmode());

		notesdisplaytiming.getValueFactory().setValue(player.getJudgetiming());
		notesdisplaytimingautoadjust.setValue(player.getNotesDisplayTimingAutoAdjustMode());

		bpmguide.setSelected(player.isBpmguide());
		gaugeautoshift.setValue(player.getGaugeAutoShift());
		bottomshiftablegauge.setValue(player.getBottomShiftableGauge());

		customjudge.setSelected(player.isCustomJudge());
		njudgepg.getValueFactory().setValue(player.getKeyJudgeWindowRatePerfectGreat());
		njudgegr.getValueFactory().setValue(player.getKeyJudgeWindowRateGreat());
		njudgegd.getValueFactory().setValue(player.getKeyJudgeWindowRateGood());
		sjudgepg.getValueFactory().setValue(player.getScratchJudgeWindowRatePerfectGreat());
		sjudgegr.getValueFactory().setValue(player.getScratchJudgeWindowRateGreat());
		sjudgegd.getValueFactory().setValue(player.getScratchJudgeWindowRateGood());
		longnotemargin.getValueFactory().setValue(player.getLongnoteMarginRate());
		minemode.getSelectionModel().select(player.getMineMode());
		scrollmode.getSelectionModel().select(player.getScrollMode());
		longnotemode.getSelectionModel().select(player.getLongnoteMode());
		longnoterate.setValue(player.getLongnoteRate());
		hranthresholdbpm.getValueFactory().setValue(player.getHranThresholdBPM());
		judgeregion.setSelected(player.isShowjudgearea());
		markprocessednote.setSelected(player.isMarkprocessednote());
		extranotedepth.getValueFactory().setValue(player.getExtranoteDepth());

		autosavereplay1.getSelectionModel().select(player.getAutoSaveReplay()[0]);
		autosavereplay2.getSelectionModel().select(player.getAutoSaveReplay()[1]);
		autosavereplay3.getSelectionModel().select(player.getAutoSaveReplay()[2]);
		autosavereplay4.getSelectionModel().select(player.getAutoSaveReplay()[3]);

		String[] targets = player.getTargetlist();
		target.getItems().setAll(targets);
		target.setValue(player.getTargetid());
		showhiddennote.setSelected(player.isShowhiddennote());

		irController.update(player);
		streamController.update(player);

		pc = null;
		playconfig.setValue(PlayMode.BEAT_7K);
		updatePlayConfig();

		inputController.update(player);
		skinController.update(player);
	}

	/**
	 * ダイアログの項目をconfig.xmlに反映する
	 */
	public void commit() {
		config.setImeBridgeEnabled(imeBridgeEnabled.isSelected());
	    videoController.commit(config);
		audioController.commit();
		musicselectController.commit();
		obsController.commit(config);
		discordWebhookController.commit(config);

		config.setPlayername(players.getValue());

		config.setBgmpath(bgmpath.getText());
		config.setSoundpath(soundpath.getText());

		resourceController.commit();

        // jkoc_hack is integer but *.setJKOC needs boolean type

        config.setCacheSkinImage(usecim.isSelected());

		config.setEnableIpfs(enableIpfs.isSelected());
		config.setDownloader(downloader.getValue() != null ? downloader.getValue() : "");

		config.setClipboardWhenScreenshot(clipboardScreenshot.isSelected());

		commitPlayer();

		Config.write(config);

	}

	@FXML
	private void changeIndependentPlaySides() {
		if (player == null || player.isIndependentPlaySides() == independentPlaySides.isSelected()) return;
		inputController.commit();
		skinController.commit();
		player.setIndependentPlaySides(independentPlaySides.isSelected());
		inputController.refreshSlots();
		skinController.update(player);
	}

	public void commitPlayer() {
		if(player == null) {
			return;
		}
		if(playername.getText().length() > 0) {
			player.setName(playername.getText());
		}
		commitSecondaryScoring(player);

		videoController.commitPlayer(player);
		musicselectController.commitPlayer();

		player.setRandom(scoreop.getValue());
		player.setRandom2(scoreop2.getValue());
		player.setRandomLuck(randomluck.getValue());
		player.setDoubleoption(doubleop.getValue());
		player.setKeyModeConvert(keymodeconvert.getValue());
		player.setDoubleMirrorScratch(doublemirrorscratch.getValue());
		player.setSevenToNinePattern(seventoninepattern.getValue() + 1);
		player.setSevenToNineType(seventoninetype.getValue());
		player.setExitPressDuration(getValue(exitpressduration));
		player.setChartPreview(chartpreview.isSelected());
		player.setGuideSE(guidese.isSelected());
		player.setGuideSEAtLNStart(lnGuideSETiming.getSelectionModel().getSelectedIndex() == LN_GUIDE_SE_START);
		player.setWindowHold(windowhold.isSelected());
		player.setGauge(gaugeop.getValue());
		player.setLnmode(lntype.getValue());
		player.setJudgetiming(getValue(notesdisplaytiming));
		player.setNotesDisplayTimingAutoAdjustMode(notesdisplaytimingautoadjust.getValue() != null ? notesdisplaytimingautoadjust.getValue() : 0);

		player.setBpmguide(bpmguide.isSelected());
		player.setGaugeAutoShift(gaugeautoshift.getValue());
		player.setBottomShiftableGauge(bottomshiftablegauge.getValue());
		player.setCustomJudge(customjudge.isSelected());
		player.setKeyJudgeWindowRatePerfectGreat(getValue(njudgepg));
		player.setKeyJudgeWindowRateGreat(getValue(njudgegr));
		player.setKeyJudgeWindowRateGood(getValue(njudgegd));
		player.setScratchJudgeWindowRatePerfectGreat(getValue(sjudgepg));
		player.setScratchJudgeWindowRateGreat(getValue(sjudgegr));
		player.setScratchJudgeWindowRateGood(getValue(sjudgegd));
		player.setLongnoteMarginRate(getValue(longnotemargin));
		player.setMineMode(minemode.getValue());
		player.setScrollMode(scrollmode.getValue());
		player.setLongnoteMode(longnotemode.getValue());
		player.setLongnoteRate(longnoterate.getValue());
		player.setHranThresholdBPM(getValue(hranthresholdbpm));
		player.setMarkprocessednote(markprocessednote.isSelected());
		player.setExtranoteDepth(extranotedepth.getValue());

		player.setAutoSaveReplay( new int[]{autosavereplay1.getValue(),autosavereplay2.getValue(),
				autosavereplay3.getValue(),autosavereplay4.getValue()});

		player.setShowjudgearea(judgeregion.isSelected());
		player.setTargetid(target.getValue());

		player.setShowhiddennote(showhiddennote.isSelected());

		inputController.commit();
		irController.commit();
		streamController.commit();

		updatePlayConfig();
		skinController.commit();

		PlayerConfig.write(config.getPlayerpath(), player);
	}

    @FXML
	public void addBGMPath() {
    	String s = showDirectoryChooser("BGMのルートフォルダを選択してください");
    	if(s != null) {
        	bgmpath.setText(s);
    	}
	}

    @FXML
	public void addSoundPath() {
    	String s = showDirectoryChooser("効果音のルートフォルダを選択してください");
    	if(s != null) {
    		soundpath.setText(s);
    	}
	}

    private String showFileChooser(String title) {
    	FileChooser chooser = new FileChooser();
		chooser.setTitle(title);
		File f = chooser.showOpenDialog(null);
		return f != null ? f.getPath() : null;
    }

    private String showDirectoryChooser(String title) {
		DirectoryChooser chooser = new DirectoryChooser();
		chooser.setTitle(title);
		File f = chooser.showDialog(null);
		return f != null ? f.getPath() : null;
    }

	private PlayMode pc = null;

    @FXML
	public void updatePlayConfig() {
		if (pc != null) {
			PlayConfig conf = player.getPlayConfig(Mode.valueOf(pc.name())).getPlayconfig();
			conf.setHispeed(getValue(hispeed).floatValue());
			conf.setDuration(getValue(gvalue));
			conf.setEnableConstant(enableConstant.isSelected());
			conf.setConstantFadeinTime(getValue(constFadeinTime));
			conf.setHispeedMargin(getValue(hispeedmargin).floatValue());
			conf.setFixhispeed(fixhispeed.getValue());
			conf.setEnablelanecover(enableLanecover.isSelected());
			conf.setLanecover(getValue(lanecover) / 1000f);
			conf.setLanecovermarginlow(getValue(lanecovermarginlow) / 1000f);
			conf.setLanecovermarginhigh(getValue(lanecovermarginhigh) / 1000f);
			conf.setLanecoverswitchduration(getValue(lanecoverswitchduration));
			conf.setEnablelift(enableLift.isSelected());
			conf.setEnablehidden(enableHidden.isSelected());
			conf.setLift(getValue(lift) / 1000f);
			conf.setHidden(getValue(hidden) / 1000f);
			conf.setJudgetype(JudgeAlgorithm.values()[judgealgorithm.getValue()].name());
			conf.setHispeedAutoAdjust(hispeedautoadjust.isSelected());
			conf.setAnalogScratchHispeed(analogScratchHispeed.isSelected());
		}
		pc = playconfig.getValue();
		updatePrimaryScoring(player);
		PlayConfig conf = player.getPlayConfig(Mode.valueOf(pc.name())).getPlayconfig();
		hispeed.getValueFactory().setValue((double) conf.getHispeed());
		gvalue.getValueFactory().setValue(conf.getDuration());
		enableConstant.setSelected(conf.isEnableConstant());
		constFadeinTime.getValueFactory().setValue(conf.getConstantFadeinTime());
		hispeedmargin.getValueFactory().setValue((double) conf.getHispeedMargin());
		fixhispeed.setValue(conf.getFixhispeed());
		enableLanecover.setSelected(conf.isEnablelanecover());
		lanecover.getValueFactory().setValue((int) (conf.getLanecover() * 1000));
		lanecovermarginlow.getValueFactory().setValue((int) (conf.getLanecovermarginlow() * 1000));
		lanecovermarginhigh.getValueFactory().setValue((int) (conf.getLanecovermarginhigh() * 1000));
		lanecoverswitchduration.getValueFactory().setValue(conf.getLanecoverswitchduration());
		enableLift.setSelected(conf.isEnablelift());
		enableHidden.setSelected(conf.isEnablehidden());
		lift.getValueFactory().setValue((int) (conf.getLift() * 1000));
		hidden.getValueFactory().setValue((int) (conf.getHidden() * 1000));
		judgealgorithm.setValue(JudgeAlgorithm.getIndex(conf.getJudgetype()));
		hispeedautoadjust.setSelected(conf.isEnableHispeedAutoAdjust());
		analogScratchHispeed.setSelected(conf.isAnalogScratchHispeed());
	}

	private <T> T getValue(Spinner<T> spinner) {
		spinner.getValueFactory()
				.setValue(spinner.getValueFactory().getConverter().fromString(spinner.getEditor().getText()));
		return spinner.getValue();
	}

    @FXML
	public void start() {
		bms.player.beatoraja.DesktopLauncher.markGameStart();
		commit();
		if (songUpdates.isBusy()) {
			// 終わっていない分はゲーム側で続ける。 / The game continues what is left.
			final List<SongUpdateTask> unfinished = songUpdates.cancelAll();
			stopSongUpdate(() -> startGame(unfinished));
		} else {
			startGame(List.of());
		}
	}

	private void startGame(List<SongUpdateTask> unfinished) {
		try {
			bms.player.beatoraja.DesktopLauncher.startGame(config, gameArguments(songUpdated, unfinished));
			closeLauncher();
		} catch (IOException e) {
			Logger.getGlobal().log(java.util.logging.Level.SEVERE, "Game process launch failed", e);
			new Alert(Alert.AlertType.ERROR, e.getMessage(), ButtonType.OK).showAndWait();
		}
	}

	static String[] gameArguments(boolean songUpdated, List<SongUpdateTask> unfinished) {
		if (unfinished.isEmpty()) {
			return songUpdated ? new String[]{"-s", "--song-updated"} : new String[]{"-s"};
		}
		// 全ルートの差分更新は、フォルダ単位の依頼も含む。 / A differential update of every root covers single folders too.
		final long rebuildTime = unfinished.stream().mapToLong(SongUpdateTask::rebuildTime).max().getAsLong();
		return new String[]{"-s", "--song-updated", MainLoader.CONTINUE_SONG_UPDATE + rebuildTime};
	}

    @FXML
	public void loadAllBMS() {
		commit();
		if (checkIfLoadBMS()) {
			loadBMS(null, true);
		}
	}

    @FXML
	public void loadDiffBMS() {
		commit();
		if (checkIfLoadBMS()) {
			loadBMS(null, false);
		}
	}

	public void loadBMSPath(String updatepath){
		commit();
    	loadBMS(updatepath, false);
	}

	/**
	 * BMSを読み込み、楽曲データベースを更新する
	 *
	 * @param updateAll
	 *            falseの場合は追加削除分のみを更新する
	 */
	public void loadBMS(String updatepath, boolean updateAll) {
		commit();
		if (afterSongUpdate != null) {
			// 起動か終了の直前。追加したフォルダは設定に残り、次の更新で読み込む。 / About to start or exit; the next update reads the saved roots.
			return;
		}

		final String playername = players.getValue();
		final String infopath = config.isUseSongInfo() ? config.getSonginfopath() : null;
		songUpdates.request(new SongUpdateTask(updatepath, config.getBmsroot(),
				updateAll ? SongUpdateTask.newRebuildTime() : SongUpdateTask.DIFFERENTIAL, () -> false), task -> {
			SongDatabaseAccessor songdb = songDatabaseAccessorResolver.get(config, playername);
			SongInformationAccessor infodb = infopath != null ? new SongInformationAccessor(infopath) : null;
			Logger.getGlobal().info("song.db更新開始");
			final boolean completed = songdb.updateSongDatas(task, infodb);
			Logger.getGlobal().info(completed ? "song.db更新完了" : "song.db更新終了(未完了)");
			return completed;
		});
		if (songUpdateTimer == null) {
			songUpdateTimer = new Timeline(new KeyFrame(Duration.millis(100), event -> refreshSongUpdate()));
			songUpdateTimer.setCycleCount(Timeline.INDEFINITE);
		}
		songUpdatePanel.setVisible(true);
		songUpdatePanel.setManaged(true);
		songUpdateCancel.setVisible(true);
		songUpdateCancel.setDisable(false);
		updateDatabaseButton.setDisable(true);
		rebuildDatabaseButton.setDisable(true);
		refreshSongUpdate();
		songUpdateTimer.play();
	}

	/** 更新スレッドから呼ばれる */
	private void songUpdateFinished(SongUpdateTask task, boolean completed) {
		Platform.runLater(() -> {
			if (completed) {
				songUpdated = true;
			}
			songUpdateStatus.setText(songUpdateResult(task, completed));
		});
	}

	private static String songUpdateResult(SongUpdateTask task, boolean completed) {
		final ResourceBundle bundle = ResourceBundle.getBundle("resources.UIResources");
		final String key = completed ? "SONG_UPDATE_COMPLETED" : task.isCancelled() ? "SONG_UPDATE_CANCELLED" : "SONG_UPDATE_FAILED";
		return MessageFormat.format(bundle.getString(key), task.progress().updated());
	}

	static String songUpdateText(SongUpdateTask task) {
		final ResourceBundle bundle = ResourceBundle.getBundle("resources.UIResources");
		if (task.isCancelled()) {
			return bundle.getString("SONG_UPDATE_STOPPING");
		}
		final SongUpdateTask.Progress progress = task.progress();
		return switch (progress.phase()) {
			case QUEUED, SCANNING -> MessageFormat.format(bundle.getString("SONG_UPDATE_SCANNING"), progress.found());
			case UPDATING, WAITING -> MessageFormat.format(bundle.getString("SONG_UPDATE_UPDATING"), progress.processed(),
					progress.total(), progress.updated());
			case FINISHING, ENDED -> bundle.getString("SONG_UPDATE_FINISHING");
		};
	}

	/** 進捗表示を更新し、すべて終わっていたら元の状態に戻す */
	private void refreshSongUpdate() {
		final SongUpdateTask task = songUpdates.current();
		if (task != null) {
			songUpdateProgress.setProgress(task.progress().ratio());
			songUpdateStatus.setText(songUpdateText(task));
			return;
		}
		if (songUpdates.isBusy()) {
			return;
		}
		songUpdateTimer.stop();
		songUpdateProgress.setProgress(songUpdateCancel.isDisabled() ? 0 : 1);
		songUpdateCancel.setVisible(false);
		updateDatabaseButton.setDisable(false);
		rebuildDatabaseButton.setDisable(false);
		controlPanel.setDisable(false);
		final Runnable next = afterSongUpdate;
		afterSongUpdate = null;
		if (next != null) {
			// 終了処理やダイアログを、アニメーションの処理の外で行う。 / Not inside animation processing, where dialogs are not allowed.
			Platform.runLater(next);
		}
	}

	private void stopSongUpdate(Runnable next) {
		afterSongUpdate = next;
		controlPanel.setDisable(true);
		songUpdateCancel.setDisable(true);
	}

	@FXML
	public void cancelSongUpdate() {
		songUpdates.cancelAll();
		songUpdateCancel.setDisable(true);
	}

	private boolean checkIfLoadBMS() {
		Alert confirmAlert = new Alert(Alert.AlertType.NONE, dbUpdateCheckDialogMessage, ButtonType.OK, ButtonType.CANCEL);
		ButtonType confirmResult = confirmAlert.showAndWait().orElse(ButtonType.CANCEL);
		return confirmResult == ButtonType.OK;
	}

    @FXML
	public void importScoreDataFromLR2() {
		FileChooser chooser = new FileChooser();
		chooser.getExtensionFilters().setAll(new ExtensionFilter("Lunatic Rave 2 Score Database File", "*.db"));
		chooser.setTitle("LRのスコアデータベースを選択してください");
		File dir = chooser.showOpenDialog(null);
		if (dir == null) {
			return;
		}

		try {
			String player = players.getValue();
			SongDatabaseAccessor songdb = songDatabaseAccessorResolver.get(config, player);
			ScoreDatabaseAccessor scoredb = new ScoreDatabaseAccessor(config.getPlayerpath() + File.separatorChar + player + File.separatorChar + "score.db");
			scoredb.createTable();

			ScoreDataImporter scoreimporter = new ScoreDataImporter(scoredb);
			scoreimporter.importFromLR2ScoreDatabase(dir.getPath(), songdb);

		} catch (ClassNotFoundException e1) {
		}

	}

    @FXML
	public void exit() {
		requestExit();
	}

	/**
	 * ランチャーを閉じる。楽曲の読み込み中なら確認し、中断が済んでから閉じる
	 *
	 * @return すぐに閉じたらtrue
	 */
	public boolean requestExit() {
		if (afterSongUpdate != null) {
			return false;
		}
		commit();
		if (songUpdates.isBusy()) {
			final String message = ResourceBundle.getBundle("resources.UIResources").getString("SONG_UPDATE_EXIT_MESSAGE");
			if (new Alert(Alert.AlertType.NONE, message, ButtonType.OK, ButtonType.CANCEL).showAndWait()
					.orElse(ButtonType.CANCEL) != ButtonType.OK) {
				return false;
			}
			if (songUpdates.isBusy()) {
				songUpdates.cancelAll();
				stopSongUpdate(this::closeLauncher);
				return false;
			}
		}
		closeLauncher();
		return true;
	}

	private void closeLauncher() {
		if (tableEditorStage != null && tableEditorStage.isShowing()) {
			openTableEditorButton.getScene().getWindow().hide();
			return;
		}
		Platform.exit();
		System.exit(0);
	}

	@FunctionalInterface
	public interface SongDatabaseAccessorResolver {
		public SongDatabaseAccessor get(Config config, String playername) throws ClassNotFoundException;
	}

	static class OptionListCell extends ListCell<Integer> {

		private final String[] strings;

		public OptionListCell(String[] strings) {
			this.strings = strings;
		}

		@Override
		protected void updateItem(Integer arg0, boolean arg1) {
			super.updateItem(arg0, arg1);
			if (arg0 != null) {
				setText(strings[arg0]);
			}
		}
	}

	enum PlayMode {
		BEAT_5K("5KEYS"),
		BEAT_7K("7KEYS"),
		BEAT_10K("10KEYS"),
		BEAT_14K("14KEYS"),
		POPN_9K("9KEYS"),
		KEYBOARD_24K("24KEYS"),
		KEYBOARD_24K_DOUBLE("24KEYS DOUBLE");

		public final String name;

		private PlayMode(String name) {
			this.name = name;
		}

		public String toString() {
			return name;
		}
	}
}
