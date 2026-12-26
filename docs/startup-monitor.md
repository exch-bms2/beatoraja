# Startup Monitor

The Launcher's Video settings include a Startup Monitor selector. Automatic is the default and retains the existing platform-default startup placement. The choice applies to the game, not the JavaFX Launcher window.

`config_sys.json` stores `startupMonitor` as `null` (automatic), or an object with `name`, `x`, and `y`. The coordinates identify the monitor's virtual desktop origin, not the desired window position. Native handles and enumeration indices are never persisted.

At game startup the monitor list is queried again. A unique name matches even after desktop rearrangement; duplicate names require an unambiguous name-and-position match. Missing or ambiguous choices fall back to the primary monitor with a warning, without erasing the preference. Reopening the Launcher refreshes its monitor inventory.

WINDOW and BORDERLESS are centered in the selected monitor's work area using GLFW screen coordinates. BORDERLESS retains its existing undecorated-window semantics, not a new desktop-sized fullscreen mode. FULLSCREEN uses matching modes of the selected monitor, preserving the highest-refresh-rate selection policy.

The Launcher offers every resolution that fits the monitor's desktop or one of its modes for FULLSCREEN, not just exact modes. Some systems report very few modes: a Retina MacBook may match only WUXGA, and native Wayland usually reports just the current mode. A resolution the monitor does not support still starts in fullscreen: the desktop mode is requested and the skin, laid out for the configured resolution, is scaled to the whole screen (stretched when the aspect ratios differ), as after switching with F4. The stored resolution is not rewritten. GLFW may pick the closest mode instead of the desktop one; on a Retina MacBook with a 1470x956 desktop it switches to 1920x1200. A window is used only when the monitor reports no mode at all.

Window dimensions, skin coordinates and input remain logical; framebuffer scale is not applied to desktop positions. Existing fullscreen toggling follows the window's current monitor and restores its previous bounds. Native Wayland does not allow application-controlled window placement: the selection applies only to fullscreen requests, and the compositor controls windowed placement. On Wayland, subsequent fullscreen requests reuse the configured monitor when available.

Monitor enumeration in the Launcher runs in an isolated GLFW probe process. macOS retains the JavaFX parent / `-XstartOnFirstThread` game-and-probe child arrangement. No new library, native binary, or Ant build change is required.

Classpath-isolation re-execution also restores the macOS first-thread flag for game/probe JVMs, since the Java launcher does not always report that flag through RuntimeMXBean. IR workers do not inherit it.

## Verification

Use a JavaFX-enabled JDK 17. None of these tests read or write player settings.

```sh
./gradlew regressionStartupMonitorTest regressionWindowModeControllerTest
./gradlew lwjgl3LauncherSmokeTest
./gradlew lwjgl3StartupMonitorSmokeTest
./gradlew lwjgl3StartupMonitorSmokeTest -PmonitorTestIndex=1 -PmonitorTestFullscreen=true
./gradlew lwjgl3StartupMonitorSmokeTest -PmonitorTestIndex=1 -PmonitorTestStartFullscreen=true
./gradlew lwjgl3StartupMonitorSmokeTest -PmonitorTestStartFullscreen=true -PmonitorTestResolution=HD
./gradlew lwjgl3HiDpiSmokeTest
./gradlew build distZip packagedZipSmokeTest
./gradlew packagedGameIntegrationTest fatJarGameIntegrationTest
```

Monitor test indices are zero-based runtime indices, used only to select an attached test monitor; they are not saved configuration. The default test target is the last connected monitor. Fullscreen testing is opt-in because it changes the desktop. Startup fullscreen uses the current desktop resolution when represented by the existing Resolution enum, otherwise it exercises the scaling policy for unsupported resolutions; `monitorTestResolution` picks a resolution by its enum name.

The headless regression covers automatic selection, reordering, disconnection, duplicate names, desktop rearrangement, old/invalid configuration, JSON round trips, negative coordinates, work-area placement, logical dimensions, borderless semantics, selected-monitor fullscreen refresh selection, unavailable resolutions, the fullscreen resolution list, and Wayland placement policy. The Launcher smoke test loads the real FXML in English and Japanese and checks saving automatic, selected, and disconnected preferences before launching a real GLFW child.

The packaged game integration tests use a deliberately disconnected monitor preference and verify that the real game logs the fallback, while Launcher saving preserves the original preference. Both thin ZIP and Fat JAR variants use isolated generated settings and songs.

Physical multi-monitor testing is still needed for mixed scaling, connection changes, same-model displays, and per-OS window-manager behavior. Software tests and single-monitor runs do not establish physical multi-monitor correctness.
