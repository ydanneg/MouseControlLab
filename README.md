# Mouse Control Lab

Kotlin/JVM + Compose Desktop (JDK 21). Initial educational USB HID test-bench prototype. No hardware is required for Simulator mode; it never moves the system mouse. The real-device mode is deliberately limited to firmware probing and a single explicit movement after the user connects a port and clicks the test button. It is not designed for application-specific automation or evasion.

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

## Simulator walkthrough

1. Simulator is selected on launch. Enable the switch.
2. Select a profile and edit X, Y, and interval.
3. Run a one-second test to see a finite trajectory.
4. Save profiles to JSON in the user configuration directory.
5. On Windows, Ctrl+Alt+F8 toggles simulator armed status, F9/F10 adjust Y, F11 selects the next profile, F12 stops. A hotkey only updates application state and will not produce a hardware command.
6. On Linux/macOS, use the app controls (global hotkeys are Windows-only).

## Architecture

- `core`: model, validation, profile persistence, finite-run calculation.
- `makcu`: transport interface implementation, deterministic simulator, limited serial bench adapter, serial command encoding.
- `hotkeys`: Windows JNA global hotkeys and dedicated message loop.
- `app`: Compose Desktop UI and test trajectory.

## Later: real hardware

- Connect device and physically attached mouse in a controlled desktop test environment.
- Check the COM port, firmware version, and supported baud rate. Select MAKCU USB, enter port, select baud, and click Connect & probe.
- The prototype expects the v3-style ASCII command protocol and prompt framing. Verify on the physical firmware before relying on it; later MAKCU firmware may differ.
- Hardware testing is limited to one bounded relative movement on explicit click, no continuous automatic hardware movement.
- Close other programs holding the COM port. No firmware changes, device identity changes, or driver installation are implemented.

Reference: https://makcu.com/en/information/ and https://makcu.k4tech.net/native/protocol

## Verification status

This is a source-only starter project. Static file checks were performed in a Linux environment with JDK 21, but Gradle and the dependencies were not available, so compilation, unit-test execution, Windows hotkey registration, and physical communication are unverified. Run `gradle test :app:run` on your machine before relying on it.
