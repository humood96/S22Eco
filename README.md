**S22 Eco** is a lightweight, open-source root utility designed to reduce heat, improve battery endurance, and keep daily performance smooth on the Samsung Galaxy S22 series and other compatible rooted Android devices.

Built with **Jetpack Compose** and **Material 3**, it offers one-tap CPU/GPU power profiling, real-time status monitoring, background app restriction tools, and quick battery diagnostics—all in a clean, bilingual (English / Arabic RTL) interface.

### Key Features
- **One-Tap Power Profiles** (`Eco (Daily)`, `Max Eco`, `Stock`): Dynamically detects available CPU `policy*` frequencies and scales cluster limits alongside supported GPU control backends (`kgsl-3d0` for Snapdragon/Adreno, `/sys/kernel/gpu` for Exynos, and `devfreq` fallback).
- **Live Status Monitor**: Displays real-time CPU max frequencies, GPU max power level/clock, Power Save (`low_power`) state, HWUI renderer, battery level, temperature, charge cycles, and battery protection status.
- **Background App Manager**: Restrict or restore apps using Android Standby Buckets (`restricted` / `active`) and `RUN_ANY_IN_BACKGROUND` appops (`ignore` / `allow`), with support for **Main (`u0`)**, **Secure Folder (`u150`)**, and **Dual Messenger (`u95`)** profiles, plus adding or removing custom packages.
- **Battery Diagnostics**: Pulls key `batterystats` metrics (cellular active/sleep time, partial wake locks, and kernel wake locks) with one-tap copy-to-clipboard and stats reset.
- **Modern Bilingual UI**: Supports Material You dynamic colors, dark theme, and instant English / Arabic (RTL) switching.

### Requirements
- Android 9.0+ (`minSdk 28`)
- Root access (tested with DFRoot; compatible with standard `su` root managers)

### Compatibility Notes
- Primary tuning is based on the **Galaxy S22 Ultra (SM-S908E / Snapdragon 8 Gen 1)**, while CPU/GPU profiles are calculated automatically on other rooted devices.
- Features like Secure Folder (`u150`), Dual Messenger (`u95`), battery cycle count, and battery protection readout depend on Samsung/vendor firmware and may show as unavailable on other brands.
- Current CPU cluster handling targets up to three clusters (little, mid, big); devices with four clusters may leave an extra mid cluster uncapped.
- Frequency and GPU limits are applied via sysfs at runtime and typically reset after a reboot.

### Screenshot

<img src="Screenshot_20261223_175243_S22%20Eco.jpg" width="260" alt="S22 Eco Screenshot" />

