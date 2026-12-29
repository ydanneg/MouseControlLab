# Mouse Control Lab

Mouse Control Lab is a Kotlin/JVM and Compose Desktop (JDK 21) test bench for defensive input analysis. It generates controlled motion traces and measures cursor behavior in three modes:

| Mode | Motion | Equipment |
| --- | --- | --- |
| Simulator | Virtual cursor inside the app | None |
| Software | Windows system cursor via JNA and `SendInput` | None |
| Hardware | Bounded relative motion over a serial port | MAKCU V3 |

## Run locally

Install JDK 21 and Gradle 8.12.1, then open this directory in IntelliJ IDEA or run:

```powershell
gradle :app:run
gradle test
```

Generate platform-neutral Gradle wrapper files on your development machine, if desired:

```powershell
gradle wrapper --gradle-version 8.12.1
.\gradlew.bat :app:run
.\gradlew.bat test
```

The wrapper binary is intentionally not bundled: this environment did not contain Gradle or a wrapper JAR.

## Run a motion test

1. Select a mode. Simulator is selected on launch. For Hardware, connect and probe the device before arming.
2. Select a profile, edit X, Y, and interval, and turn on the switch to arm the test. Profiles are shared across modes and can be saved to JSON in the user configuration directory.
3. Click **Run 1-second test** in Simulator or Software. For Hardware, click **Send one test movement**. Hardware sends one movement after the configured delay and caps each axis at 10 units in either direction.
4. On Windows, Ctrl+Alt+F8 toggles armed status, F9/F10 adjust Y, F11 selects the next profile, and F12 stops. Movement starts from the test button. On Linux/macOS, use the app controls.

All three modes share X, Y, and interval variation controls. X and Y default to ±2 per step, and interval variation defaults to 0 ms. Set a variation to zero to use the base value within the mode's limits. Intervals stay within 10–500 ms. Simulator and Software stop planning steps that would fall outside the one-second window. Hardware uses one sampled interval as the delay before its single step.

In Simulator, switch from **Path** to **Timeline** to see cumulative X and Y against elapsed time and the measured gaps between samples. These gaps include scheduling delays. The first gap is measured from the start of the test to the first step.

Software **Path** plots the requested relative motion. **Timeline** samples the real Windows cursor about every 10 ms during the test and plots displacement from the starting screen position. This captures physical mouse movement too, and movement between samples may be missed. Actual cursor travel depends on Windows pointer settings, and Windows restricts input injection into processes with higher integrity levels. See [GetCursorPos](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-getcursorpos), [SendInput](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-sendinput), and [MOUSEINPUT](https://learn.microsoft.com/en-us/windows/win32/api/winuser/ns-winuser-mouseinput).

## Architecture

See the [project knowledge base](docs/knowledge-base.md) for how to interpret motion traces and timing measurements.

- `core`: model, validation, profile persistence, finite-run calculation.
- `makcu`: transport interface implementation, deterministic simulator, limited serial bench adapter, serial command encoding.
- `hotkeys`: Windows JNA global hotkeys and dedicated message loop.
- `app`: Compose Desktop UI, test trajectory, and Windows `SendInput` transport.

## Later: real hardware

- Connect device and physically attached mouse in a controlled desktop test environment.
- Check the COM port, firmware version, and supported baud rate. Select Hardware (MAKCU), enter the port, select the baud rate, and click Connect & probe.
- The prototype expects the v3-style ASCII command protocol and prompt framing. Verify on the physical firmware before relying on it; later MAKCU firmware may differ.
- Hardware testing is limited to one bounded relative movement on explicit click, no continuous automatic hardware movement.
- Close other programs holding the COM port. No firmware changes, device identity changes, or driver installation are implemented.

Reference: https://makcu.com/en/information/ and https://makcu.k4tech.net/native/protocol

## Verification status

This is a source-only starter project. Static file checks were performed in a Linux environment with JDK 21, but Gradle and the dependencies were not available, so compilation, unit-test execution, Windows hotkey registration, and physical communication are unverified. Run `gradle test :app:run` on your machine before relying on it.
