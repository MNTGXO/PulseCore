# PulseCore — Advanced Android System Control & RAM Engine

**PulseCore** (`com.mntgxo.pulsecore`) is a high-performance, dark OLED **Kotlin + Jetpack Compose (Material 3)** Android system management and RAM optimization suite paired with a companion **ADB / Root / Termux CLI power script** (`scripts/pulsecore_toolkit.sh`) and automated **GitHub Actions APK Build & Release pipeline**.

Built with radical transparency: every memory delta is measured from real `ActivityManager.MemoryInfo` & `/proc/meminfo` readings — zero fake "100 GB cleaned" placebo bars.

---

## Privilege Modes (Auto-Detected at Runtime)

| Mode | Requirements | Capabilities |
|---|---|---|
| **Standard (`STD`)** | None (Android 8.0+) | Live RAM/Swap/zRAM telemetry, background process cleanup, UsageStats & StorageStats app inspection (with Usage Access), storage junk/large/duplicate scanner, hardware/battery/network/sensor diagnostics, predictive OOM regression, snapshots, PulseScore benchmark, HUD overlay, QS tile, home widget & copyable ADB power commands |
| **Assistive (`ASSIST`)** | Optional Accessibility opt-in (No Root) | Everything in Standard **plus** automated non-root **batch Force-Stop queue** that taps Android's system Force Stop confirmation dialogs on your behalf |
| **Root Kernel (`ROOT`)** | `su` (Magisk / KernelSU / APatch) | Full kernel-level `dumpsys meminfo` PSS per process, `am force-stop`, `am send-trim-memory`, `sync && echo 3 > /proc/sys/vm/drop_caches`, `/proc/sys/vm/compact_memory`, `pm trim-caches`, `pm disable-user` freeze/thaw, `vm.swappiness` slider, CPU governor switcher, instant animation scale (`0x`/`0.5x`/`1x`), Doze force-idle & root terminal |

---

## Signature Next-Generation Features (**PulseLab**)

1. **Predictive OOM Horizon (`PredictiveRamEngine`)** — Sliding-window **Ordinary Least Squares (OLS) linear regression** on available RAM over time. Computes exact memory burn rate (`MB/min`), R² trend confidence, rolling volatility (`σ`), and projected minutes remaining before Android's Low Memory Killer (LMK) begins terminating apps.
2. **Memory Constellation (`MemoryConstellationCanvas`)** — Interactive 2D gravity-packed bubble map rendered on Compose Canvas. Each app is a glowing sphere sized by RAM footprint and color-coded by risk/protection; tap any orb to inspect its full DNA or stop it immediately.
3. **Time-Travel Memory Snapshot Diff & Leak Detector (`MemorySnapshotEngine`)** — Capture named system/app memory snapshots (*Before Gaming*, *After Browsing 1h*, etc.), diff any two snapshots with per-app delta rankings, and automatically flag **suspected memory leaks** exhibiting monotonic growth across 3+ consecutive snapshots.
4. **Context-Aware Autopilot Rule Matrix (`AutopilotEngine`)** — Zero-code reactive trigger→action automation (High RAM Guard, Predictive OOM Shield, Thermal RAM Throttle, Low-Battery Hibernation, Charging Baseline Snapshot) with customizable sliders, cooldown protection, execution audit log, and 1-tap **Surge Profiles** (*Balanced*, *Gaming Surge*, *Camera Burst*, *Ultra Endurance*).
5. **Zombie Resurrection Radar (`ResurrectionTracker`)** — Tracks packages you explicitly stopped and detects apps that silently **auto-restart ("resurrect")** in the background, tracking fastest/average respawn times with one-tap Battery Restriction links and copyable `cmd appops` block commands.
6. **PulseScore Real Micro-Benchmark (`BenchmarkEngine`)** — Measures real sequential memory copy bandwidth (`MB/s`), multi-core CPU prime-sieve throughput (`kOps/s`), internal flash sequential write & read (`MB/s`), and GC reclaim latency (`ms`) with before-clean vs after-clean score comparisons.
7. **System Health DNA & Diagnostic Exporter (`ReportExporter`)** — Composite `0–100` (`S`/`A`/`B`/`C`/`D`) health grade across RAM headroom, thermals, storage, battery, and stability — exportable as a full Markdown diagnostic report via the Android Share Sheet.

---

## Core System Management

- **Live Telemetry Dashboard**: Animated radial liquid-arc RAM gauge, segmented Active/Cached/Kernel/Free bar, zRAM compression ratio, scrolling RAM+CPU sparklines, 3 cleaning profiles (*Gentle Trim*, *Deep Purge*, *Zero-Lag Surge*), and lifetime recovery log.
- **Apps & RAM Hogs Manager**: Search, filter (`All`, `Active`, `Heavy`, `User`, `System`, `Protected`, `Frozen`), sort (`RAM`, `Total Size`, `Cache`, `Recent`, `Name`, `Risk Score`), multi-select batch stop, Protected Whitelist manager, and full **App DNA Inspector** (including APK SHA-256 signing certificate fingerprint).
- **Hardware & Kernel**: Live per-core CPU frequency equalizer (`MHz`), governor switcher (Root), thermal zone readouts, SoC/ABI/SELinux/kernel details, quick links to Developer Options & Battery Optimization.
- **Storage Analyzer & Cleaner**: Internal usage bar, app cache totals, deep scanner for temp/log/bak junk, leftover APK installers, empty folders, large files (`≥ 25 MB`), and exact-size duplicate groups.
- **Battery & Power Lab**: Live voltage (`mV`), current (`mA`), power draw (`W`), temperature graph, health, cycle count (API 34+), estimated capacity (`mAh`), and Doze control.
- **Network & Live Sensors**: Real-time Rx/Tx throughput (`TrafficStats`), TCP latency ping tester (`1.1.1.1` / `8.8.8.8`), and raw live streams from Accelerometer, Gyroscope, Magnetometer, Light, Proximity, and Barometer.
- **Interactive Shell Terminal**: Built-in `sh` / `su` terminal with quick-preset command chips and a safety guard against destructive partition commands.
- **System-Wide Integrations**:
  - **Quick Settings Tile** (`Clean RAM`) in the Android notification shade
  - **Draggable Floating Telemetry HUD** pill showing RAM %, temp, download speed & 1-tap `⚡` boost
  - **Home Screen Live RAM Widget** with instant Clean button

---

## Download & Release APK via GitHub Actions

Workflow: `.github/workflows/build-and-release.yml`

1. **From Actions Artifacts (every push & PR):**
   - Open the **Actions** tab → click the latest **Build & Release PulseCore APK** run → download **`PulseCore-v<version>-release-apk`** (recommended, R8-minified & signed) or **`PulseCore-v<version>-debug-apk`**.
2. **From GitHub Releases (automatic on pushes to `Musammiln` / `main`, tags `v*`, or manual Run Workflow):**
   - Open the **Releases** page on GitHub to download `PulseCore-v<version>-release.apk`, `PulseCore-v<version>-debug.apk`, `pulsecore_toolkit.sh`, and `SHA256SUMS.txt`.
3. **Optional Persistent Signing Secrets:**
   - Out of the box, CI signs the Release APK with an ephemeral PKCS12 keystore so it installs immediately on any Android phone.
   - To keep the same signing key across future upgrades, add these repository secrets under **Settings → Secrets and variables → Actions**:
     - `KEYSTORE_BASE64` (`base64 -w0 your-release.jks`)
     - `KEYSTORE_PASSWORD`
     - `KEY_ALIAS`
     - `KEY_PASSWORD`

---

## Companion ADB / Root / Termux CLI Script

Manage any connected Android device from Linux/macOS/WSL (or directly on-device with `--local`):

```bash
chmod +x scripts/pulsecore_toolkit.sh

# Live device, RAM, zRAM, storage & battery overview
./scripts/pulsecore_toolkit.sh status

# Top 20 RAM consumers (exact dumpsys meminfo PSS)
./scripts/pulsecore_toolkit.sh top 20

# Deep clean with honest before/after MB delta
./scripts/pulsecore_toolkit.sh clean deep

# Snapper 0.5x system animations without root
./scripts/pulsecore_toolkit.sh speed 0.5

# Catch apps that auto-restart within 60 seconds of being stopped
./scripts/pulsecore_toolkit.sh watch-zombies 60

# Capture & diff memory snapshots to hunt leaks
./scripts/pulsecore_toolkit.sh snapshot before.tsv
./scripts/pulsecore_toolkit.sh snapshot after.tsv
./scripts/pulsecore_toolkit.sh diff before.tsv after.tsv

# Block a zombie app from silent background restarts
./scripts/pulsecore_toolkit.sh restrict com.example.heavyapp
```

---

## Local Build

Requires **JDK 17**, **Android SDK (API 35)**, and **Gradle 8.11.1** (or Android Studio Ladybug+):

```bash
gradle testDebugUnitTest
gradle assembleDebug assembleRelease
```

---
## Author & Maintainer
**Musammil N** (`@musammiln` / `@mntgxo`)
## License

Licensed under the [Apache License 2.0](LICENSE).
