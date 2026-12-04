package bms.player.beatoraja.launcher;

import java.util.Locale;
import java.util.ResourceBundle;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.AudioConfig.DriverType;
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
        }
        System.out.println("AudioConfigurationViewTest passed (real FXML, English/Japanese, EQ persistence and driver gating)");
        return root;
    }

    private static VBox column(HBox bands, int band) { return (VBox) bands.getChildren().get(band); }
    private static Label valueLabel(HBox bands, int band) { return (Label) column(bands, band).getChildren().get(0); }
    private static Slider slider(HBox bands, int band) { return (Slider) column(bands, band).getChildren().get(1); }
    private static Label frequencyLabel(HBox bands, int band) { return (Label) column(bands, band).getChildren().get(2); }

    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
}
