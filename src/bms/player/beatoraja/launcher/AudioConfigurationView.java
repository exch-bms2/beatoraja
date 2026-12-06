package bms.player.beatoraja.launcher;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.logging.Logger;

import com.portaudio.DeviceInfo;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.AudioConfig.DriverType;
import bms.player.beatoraja.AudioConfig.FrequencyType;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.audio.EffectParameters;
import bms.player.beatoraja.audio.EffectSettings;
import bms.player.beatoraja.audio.EffectTarget;
import bms.player.beatoraja.audio.EffectType;
import bms.player.beatoraja.audio.EqualizerControl;
import bms.player.beatoraja.audio.EqualizerSettings;
import bms.player.beatoraja.audio.PortAudioDriver;
import bms.player.beatoraja.launcher.PlayConfigurationView.OptionListCell;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Slider;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

public class AudioConfigurationView implements Initializable {

	@FXML
	private ComboBox<DriverType> audio;
	@FXML
	private ComboBox<String> audioname;
	@FXML
	private Spinner<Integer> audiobuffer;
	@FXML
	private Spinner<Integer> audiosim;
	@FXML
	private ComboBox<Integer> audiosamplerate;
	@FXML
	private Slider systemvolume;
	@FXML
	private Slider keyvolume;
	@FXML
	private Slider bgvolume;
	@FXML
	private ComboBox<FrequencyType> audioFreqOption;
	@FXML
	private ComboBox<FrequencyType> audioFastForward;
	@FXML
	private CheckBox loopResultSound;
	@FXML
	private CheckBox loopCourseResultSound;
	@FXML
	private CheckBox equalizerEnabled;
	@FXML
	private Button equalizerReset;
	@FXML
	private Label equalizerNote;
	@FXML
	private HBox equalizerBands;
	private final Slider[] equalizerSliders = new Slider[EqualizerSettings.BANDS];
	@FXML
	private Label effectNote;
	@FXML
	private VBox effectSlots;
	private final CheckBox[] effectEnabled = new CheckBox[EffectSettings.SLOTS];
	private final ComboBox<EffectType>[] effectType = newComboArray(EffectSettings.SLOTS);
	private final ComboBox<EffectTarget>[] effectTarget = newComboArray(EffectSettings.SLOTS);
	private final Slider[] effectParams = new Slider[EffectSettings.SLOTS * EffectSettings.PARAMS];
	private final Label[] effectParamNames = new Label[EffectSettings.SLOTS * EffectSettings.PARAMS];
	private final Label[] effectParamValues = new Label[EffectSettings.SLOTS * EffectSettings.PARAMS];
	
	private AudioConfig config;

	public void initialize(URL arg0, ResourceBundle arg1) {
		audio.getItems().setAll(DriverType.OpenAL, DriverType.AudioDevice, DriverType.PortAudio);
		audiosamplerate.getItems().setAll(null, 44100, 48000);

		audioFreqOption.getItems().setAll(FrequencyType.UNPROCESSED , FrequencyType.FREQUENCY, FrequencyType.SPEED);
		audioFastForward.getItems().setAll(FrequencyType.UNPROCESSED , FrequencyType.FREQUENCY);
		createEqualizerSliders();
		createEffectSlots();
	}

	@SuppressWarnings("unchecked")
	private static <T> ComboBox<T>[] newComboArray(int size) {
		return (ComboBox<T>[]) new ComboBox<?>[size];
	}

	private void createEffectSlots() {
		effectSlots.getChildren().clear();
		for (int slot = 0; slot < EffectSettings.SLOTS; slot++) {
			final int s = slot;
			CheckBox enabled = new CheckBox("FX#" + slot);
			enabled.setPrefWidth(70);
			ComboBox<EffectType> type = new ComboBox<>();
			type.getItems().setAll(EffectType.values());
			type.setValue(EffectType.NONE);
			type.setPrefWidth(120);
			ComboBox<EffectTarget> target = new ComboBox<>();
			target.getItems().setAll(EffectTarget.values());
			target.setValue(EffectTarget.MASTER);
			target.setPrefWidth(100);
			HBox row = new HBox(8, enabled, type, target);
			row.setAlignment(Pos.CENTER_LEFT);
			for (int param = 0; param < EffectSettings.PARAMS; param++) {
				final int index = slot * EffectSettings.PARAMS + param;
				Label name = new Label();
				name.setMinWidth(70);
				name.setAlignment(Pos.CENTER_RIGHT);
				Slider slider = new Slider(0, EffectSettings.PARAM_MAX, EffectSettings.DEFAULT_PARAM);
				slider.setMajorTickUnit(10);
				slider.setMinorTickCount(0);
				slider.setBlockIncrement(1);
				slider.setPrefWidth(110);
				Label value = new Label();
				value.setMinWidth(64);
				slider.valueProperty().addListener((obs, oldValue, newValue) -> updateEffectLabels(s));
				effectParams[index] = slider;
				effectParamNames[index] = name;
				effectParamValues[index] = value;
				row.getChildren().addAll(name, slider, value);
			}
			enabled.selectedProperty().addListener((obs, old, selected) -> updateEffectDisable());
			type.valueProperty().addListener((obs, old, value) -> updateEffectLabels(s));
			effectEnabled[slot] = enabled;
			effectType[slot] = type;
			effectTarget[slot] = target;
			effectSlots.getChildren().add(row);
			updateEffectLabels(slot);
		}
	}

	private void updateEffectLabels(int slot) {
		EffectType type = effectType[slot].getValue() != null ? effectType[slot].getValue() : EffectType.NONE;
		for (int param = 0; param < EffectSettings.PARAMS; param++) {
			final int index = slot * EffectSettings.PARAMS + param;
			effectParamNames[index].setText(EffectParameters.getName(type, param));
			effectParamValues[index].setText(EffectParameters.format(type, param, (int) Math.round(effectParams[index].getValue())));
		}
	}

	private void updateEffectDisable() {
		boolean unsupported = audio.getValue() == null || audio.getValue() == DriverType.OpenAL;
		effectNote.setVisible(unsupported);
		for (int slot = 0; slot < EffectSettings.SLOTS; slot++) {
			effectEnabled[slot].setDisable(unsupported);
			boolean disabled = unsupported || !effectEnabled[slot].isSelected();
			effectType[slot].setDisable(disabled);
			effectTarget[slot].setDisable(disabled);
			for (int param = 0; param < EffectSettings.PARAMS; param++) {
				effectParams[slot * EffectSettings.PARAMS + param].setDisable(disabled);
			}
		}
	}

	private void createEqualizerSliders() {
		equalizerBands.getChildren().clear();
		for (int band = 0; band < EqualizerSettings.BANDS; band++) {
			Slider slider = new Slider(EqualizerSettings.MIN_GAIN_DB, EqualizerSettings.MAX_GAIN_DB, 0);
			slider.setOrientation(Orientation.VERTICAL);
			slider.setMajorTickUnit(6);
			slider.setMinorTickCount(5);
			slider.setBlockIncrement(EqualizerControl.STEP_DB);
			slider.setSnapToTicks(true);
			slider.setShowTickMarks(true);
			slider.setPrefHeight(120);
			Label value = new Label();
			value.setMinWidth(40);
			value.setAlignment(Pos.CENTER);
			value.setText(formatGain(0));
			slider.valueProperty().addListener((obs, oldValue, newValue) -> value.setText(formatGain(newValue.floatValue())));
			Label frequency = new Label(formatFrequency(EqualizerSettings.getBandFrequency(band)));
			VBox column = new VBox(4, value, slider, frequency);
			column.setAlignment(Pos.CENTER);
			column.setMinWidth(48);
			equalizerSliders[band] = slider;
			equalizerBands.getChildren().add(column);
		}
		equalizerEnabled.selectedProperty().addListener((obs, old, selected) -> updateEqualizerDisable());
	}

	private static String formatGain(float gain) {
		int db = Math.round(EqualizerControl.roundGain(gain));
		return (db > 0 ? "+" : "") + db + "dB";
	}

	private static String formatFrequency(float hz) {
		if (hz >= 1000) {
			float k = hz / 1000f;
			return (k == Math.rint(k) ? String.valueOf((int) k) : String.valueOf(k)) + "k";
		}
		return String.valueOf((int) hz);
	}

	@FXML
	public void resetEqualizer() {
		for (Slider slider : equalizerSliders) {
			slider.setValue(0);
		}
	}

	private void updateEqualizerDisable() {
		boolean unsupported = audio.getValue() == null || audio.getValue() == DriverType.OpenAL;
		equalizerEnabled.setDisable(unsupported);
		equalizerNote.setVisible(unsupported);
		boolean slidersDisabled = unsupported || !equalizerEnabled.isSelected();
		equalizerReset.setDisable(slidersDisabled);
		for (Slider slider : equalizerSliders) {
			slider.setDisable(slidersDisabled);
		}
	}

	public void update(AudioConfig config) {
		this.config = config;
		
		audio.setValue(config.getDriver());
		audiobuffer.getValueFactory().setValue(config.getDeviceBufferSize());
		audiosim.getValueFactory().setValue(config.getDeviceSimultaneousSources());
		audiosamplerate.setValue(config.getSampleRate() > 0 ? config.getSampleRate() : null);
		audioFreqOption.setValue(config.getFreqOption());
		audioFastForward.setValue(config.getFastForward());
		systemvolume.setValue((double)config.getSystemvolume());
		keyvolume.setValue((double)config.getKeyvolume());
		bgvolume.setValue((double)config.getBgvolume());
		loopResultSound.setSelected(config.isLoopResultSound());
		loopCourseResultSound.setSelected(config.isLoopCourseResultSound());
		equalizerEnabled.setSelected(config.isEqualizerEnabled());
		for (int band = 0; band < equalizerSliders.length; band++) {
			equalizerSliders[band].setValue(config.getEqualizerGain(band));
		}
		for (int slot = 0; slot < EffectSettings.SLOTS; slot++) {
			effectEnabled[slot].setSelected(config.isEffectEnabled(slot));
			effectType[slot].setValue(EffectType.of(config.getEffectType(slot)));
			effectTarget[slot].setValue(EffectTarget.of(config.getEffectTarget(slot)));
			for (int param = 0; param < EffectSettings.PARAMS; param++) {
				effectParams[slot * EffectSettings.PARAMS + param].setValue(config.getEffectParam(slot, param));
			}
		}

		updateAudioDriver();
	}
	
	public void commit() {
		config.setDriver(audio.getValue());
		config.setDriverName(audioname.getValue());
		config.setDeviceBufferSize(audiobuffer.getValue());
		config.setDeviceSimultaneousSources(audiosim.getValue());
		config.setSampleRate(audiosamplerate.getValue() != null ? audiosamplerate.getValue() : 0);
		config.setFreqOption(audioFreqOption.getValue());
		config.setFastForward(audioFastForward.getValue());
		config.setSystemvolume((float) systemvolume.getValue());
		config.setKeyvolume((float) keyvolume.getValue());
		config.setBgvolume((float) bgvolume.getValue());
		config.setLoopResultSound(loopResultSound.isSelected());
		config.setLoopCourseResultSound(loopCourseResultSound.isSelected());
		config.setEqualizerEnabled(equalizerEnabled.isSelected());
		float[] gains = new float[equalizerSliders.length];
		for (int band = 0; band < gains.length; band++) {
			gains[band] = EqualizerControl.roundGain((float) equalizerSliders[band].getValue());
		}
		config.setEqualizer(gains);
		boolean[] enabled = new boolean[EffectSettings.SLOTS];
		int[] types = new int[EffectSettings.SLOTS];
		int[] targets = new int[EffectSettings.SLOTS];
		int[] params = new int[effectParams.length];
		for (int slot = 0; slot < EffectSettings.SLOTS; slot++) {
			enabled[slot] = effectEnabled[slot].isSelected();
			types[slot] = effectType[slot].getValue() != null ? effectType[slot].getValue().ordinal() : 0;
			targets[slot] = effectTarget[slot].getValue() != null ? effectTarget[slot].getValue().ordinal() : 0;
		}
		for (int i = 0; i < params.length; i++) {
			params[i] = (int) Math.round(effectParams[i].getValue());
		}
		config.setEffectEnabled(enabled);
		config.setEffectType(types);
		config.setEffectTarget(targets);
		config.setEffectParam(params);
	}

    @FXML
	public void updateAudioDriver() {
		switch(audio.getValue()) {
		case OpenAL:
		case AudioDevice:
			audioname.setDisable(true);
			audioname.getItems().clear();
			audiobuffer.setDisable(false);
			audiosim.setDisable(false);
			break;
		case PortAudio:
			try {
				DeviceInfo[] devices = PortAudioDriver.getDevices();
				List<String> drivers = new ArrayList<String>(devices.length);
				for(int i = 0;i < devices.length;i++) {
					if(devices[i].maxOutputChannels > 0) {
						drivers.add(PortAudioDriver.getDeviceDisplayName(devices[i]));
					}
				}
				if(drivers.size() == 0) {
					throw new RuntimeException("ドライバが見つかりません");
				}
				audioname.getItems().setAll(drivers);
				if(drivers.contains(config.getDriverName())) {
					audioname.setValue(config.getDriverName());
				} else {
					audioname.setValue(getSelectedPortAudioDeviceName(devices, drivers, config.getDriverName()));
				}
				audioname.setDisable(false);
				audiobuffer.setDisable(false);
				audiosim.setDisable(false);
//				PortAudio.terminate();
			} catch(Throwable e) {
				Logger.getGlobal().severe("PortAudioは選択できません : " + PortAudioDriver.getUnavailableMessage(e));
				audio.setValue(DriverType.OpenAL);
			}
			break;
		}
		updateEqualizerDisable();
		updateEffectDisable();
	}

	private static String getSelectedPortAudioDeviceName(DeviceInfo[] devices, List<String> drivers, String driverName) {
		String defaultDevice = PortAudioDriver.getDefaultOutputDeviceDisplayName(devices);
		if(driverName != null && !driverName.isEmpty()) {
			if(defaultDevice.endsWith(" : " + driverName)) {
				return defaultDevice;
			}
			for(DeviceInfo device : devices) {
				if(device.maxOutputChannels > 0 && driverName.equals(device.name)) {
					return PortAudioDriver.getDeviceDisplayName(device);
				}
			}
		}

		return drivers.contains(defaultDevice) ? defaultDevice : drivers.get(0);
	}
}
