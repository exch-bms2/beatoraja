package bms.player.beatoraja.launcher;

import java.util.Locale;
import java.util.ResourceBundle;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.AudioConfig.DriverType;
import bms.player.beatoraja.audio.EffectSettings;
import bms.player.beatoraja.audio.EffectTarget;
import bms.player.beatoraja.audio.EffectType;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Run on the JavaFX thread as part of Lwjgl3LauncherProcessSmokeTest. Never selects PortAudio. */
public final class AudioConfigurationViewTest {
    public static Parent verify() throws Exception {
        Parent root = null;
        for (Locale locale : new Locale[]{Locale.ROOT, Locale.JAPAN}) {
            var loader = new FXMLLoader(AudioConfigurationView.class.getResource("AudioConfigurationView.fxml"),
                    ResourceBundle.getBundle("resources.UIResources", locale));
            root = loader.load();
            AudioConfigurationView view = loader.getController();
            var enabled = (CheckBox) loader.getNamespace().get("equalizerEnabled");
            var bands = (HBox) loader.getNamespace().get("equalizerBands");
            @SuppressWarnings("unchecked")
            var driver = (ComboBox<DriverType>) loader.getNamespace().get("audio");
            check(bands.getChildren().size() == 7, "Seven EQ bands in " + locale);

            var config = new AudioConfig();
            config.setDriver(DriverType.AudioDevice);
            config.setEqualizerEnabled(true);
            config.setEqualizer(new float[]{-12, -3, 0, 2, 5, 9, 12});
            view.update(config);
            check(enabled.isSelected() && !enabled.isDisabled(), "EQ enabled for AudioDevice");
            Slider first = slider(bands, 0);
            check(first.getValue() == -12 && !first.isDisabled(), "Saved gain displayed");
            check("-12dB".equals(valueLabel(bands, 0).getText()) && "+12dB".equals(valueLabel(bands, 6).getText()),
                    "Gain labels");
            check("62".equals(frequencyLabel(bands, 0).getText()) && "6.25k".equals(frequencyLabel(bands, 5).getText()),
                    "Frequency labels");

            slider(bands, 3).setValue(4.4);
            view.commit();
            check(config.getEqualizerGain(3) == 4f && config.isEqualizerEnabled(), "Commit rounds to 1dB");

            enabled.setSelected(false);
            check(first.isDisabled(), "Sliders disabled while EQ is off");
            view.commit();
            check(!config.isEqualizerEnabled() && config.getEqualizerGain(0) == -12f, "Disabling keeps gains");

            driver.setValue(DriverType.OpenAL);
            view.updateAudioDriver();
            check(enabled.isDisabled() && first.isDisabled(), "EQ unavailable with OpenAL");
            check(((Label) loader.getNamespace().get("equalizerNote")).isVisible(), "OpenAL note shown");

            driver.setValue(DriverType.AudioDevice);
            view.updateAudioDriver();
            enabled.setSelected(true);
            view.resetEqualizer();
            view.commit();
            check(config.getEqualizerSettings().isFlat() && config.isEqualizerEnabled(), "Reset to 0dB");

            verifyEffects(loader, view, config, driver, locale);
        }
        System.out.println("AudioConfigurationViewTest passed (real FXML, English/Japanese, EQ/FX persistence and driver gating)");
        return root;
    }

    @SuppressWarnings("unchecked")
    private static void verifyEffects(FXMLLoader loader, AudioConfigurationView view, AudioConfig config,
            ComboBox<DriverType> driver, Locale locale) {
        var slots = (VBox) loader.getNamespace().get("effectSlots");
        check(slots.getChildren().size() == EffectSettings.SLOTS, "Three FX slots in " + locale);
        config.setEffectEnabled(1, true);
        config.setEffectType(1, EffectType.DELAY.ordinal());
        config.setEffectTarget(1, EffectTarget.BGM.ordinal());
        config.setEffectParam(1, 0, 0);
        config.setEffectParam(1, 1, 100);
        view.update(config);
        var row = (HBox) slots.getChildren().get(1);
        var enabled = (CheckBox) row.getChildren().get(0);
        var type = (ComboBox<EffectType>) row.getChildren().get(1);
        var target = (ComboBox<EffectTarget>) row.getChildren().get(2);
        var p0 = (Slider) row.getChildren().get(4);
        check(enabled.isSelected() && type.getValue() == EffectType.DELAY && target.getValue() == EffectTarget.BGM,
                "FX slot loaded");
        check("Time".equals(((Label) row.getChildren().get(3)).getText())
                && "10ms".equals(((Label) row.getChildren().get(5)).getText())
                && "90%".equals(((Label) row.getChildren().get(8)).getText()), "FX param labels follow type");
        type.setValue(EffectType.LOWPASS);
        check("Cutoff".equals(((Label) row.getChildren().get(3)).getText())
                && "100Hz".equals(((Label) row.getChildren().get(5)).getText()), "Labels update on type change");
        p0.setValue(49.6);
        view.commit();
        check(config.getEffectType(1) == EffectType.LOWPASS.ordinal() && config.getEffectParam(1, 0) == 50
                && config.isEffectEnabled(1) && config.getEffectTarget(1) == EffectTarget.BGM.ordinal(), "FX commit");

        var firstRow = (HBox) slots.getChildren().get(0);
        check(((ComboBox<?>) firstRow.getChildren().get(1)).isDisabled(), "Disabled slot controls are disabled");
        driver.setValue(DriverType.OpenAL);
        view.updateAudioDriver();
        check(enabled.isDisabled() && p0.isDisabled(), "FX unavailable with OpenAL");
        check(((Label) loader.getNamespace().get("effectNote")).isVisible(), "OpenAL FX note shown");
        driver.setValue(DriverType.AudioDevice);
        view.updateAudioDriver();
        check(!enabled.isDisabled() && !p0.isDisabled(), "FX available again");
    }

    private static VBox column(HBox bands, int band) { return (VBox) bands.getChildren().get(band); }
    private static Label valueLabel(HBox bands, int band) { return (Label) column(bands, band).getChildren().get(0); }
    private static Slider slider(HBox bands, int band) { return (Slider) column(bands, band).getChildren().get(1); }
    private static Label frequencyLabel(HBox bands, int band) { return (Label) column(bands, band).getChildren().get(2); }

    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
}
