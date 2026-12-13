# OpenMW-DS on Anbernic RG DS

This is the RG DS focused OpenMW-DS fork. It detects RG DS hardware, selects its device profile on
first launch, and uses the flexible Android multi-display window path so the game and companion can
run on separate panels. The normal RG DS arrangement is inferred from Android's main display and
the other public display; saved screen choices survive restarts. Firmware that reports the panels in
an unusual order can be corrected once in Settings.

Build the installable debug APK with `BUILD_RGDS.bat` after Android SDK/NDK/CMake are installed in
`.android-sdk`. The output is `app/build/outputs/apk/debug/app-debug.apk`.

## First launch

1. Boot the RG DS into Android and install/run the APK there. The Linux firmware is not supported
   by this Android app.
2. The RG DS profile is selected automatically on first launch. Start a game; the default is the
   main panel for the game and the other panel for the companion.
3. If the panels are reversed, open **Settings → Device → Anbernic RG DS**, use **Identify screens**,
   and swap the game and second-screen choices once. If only one display appears, the current
   firmware is not exposing the panels separately to Android, so separate windows cannot be placed.
4. If controller input is not active after the companion opens as a separate app window, tap the
   game screen once.

The **Resolution** option reads the selected game panel's actual size (640×480 on the RG DS). The
fork starts with a 30 fps cap, two preload workers, and reduced water reflection work to leave more
headroom on the RK3568. These are conservative defaults, not measured guarantees, and can be changed
in the settings editor. Open **Settings → Report a Problem** to create a diagnostic file if either
panel remains blank.

The Android display arrangement and input routing can vary by stock firmware and Android-based
custom firmware. Physical RG DS testing is still needed to confirm display routing, controller focus,
frame pacing, and thermals across stock firmware versions.
