# Controller input regression

`controller_input.c` compiles the real `port/src/input.c` sampler with
deterministic SDL axis/button readings and touch-state fixtures. It checks
controller aiming and movement, idle/disabled touch, mixed touch/controller
input, menu navigation, the layout editor, stick swapping, touch-only play
and release. No ROM is used. Hardware discovery and Android device-specific
SDL mappings are outside this test.

On Windows, using the sibling `build-deps` toolchain from the Android setup:

```powershell
python android/tests/build_controller_input.py
python android/tests/build_controller_input.py --before
```

The second command builds the same checks against `v1.2:port/src/input.c`.
Executables are written into the ignored `build-controller-test` directory.
Run them on a disposable x86_64 Android emulator, with the matching SDL2
library in `/data/local/tmp`:

```sh
adb push build-controller-test/controller_test /data/local/tmp/
adb push ../build-deps/sdl2-android-install/x86_64/lib/libSDL2.so /data/local/tmp/
adb shell chmod 755 /data/local/tmp/controller_test
adb shell 'LD_LIBRARY_PATH=/data/local/tmp /data/local/tmp/controller_test'
```

The original v1.2 sampler fails six of the twelve checks; the corrected
sampler passes all twelve. Test the APK on the affected physical handheld
as well before treating its controller mapping as confirmed.
