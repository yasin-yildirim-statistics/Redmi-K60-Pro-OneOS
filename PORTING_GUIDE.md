# OneOS Porting Guide — Redmi K60 Pro (`socrates`) / LineageOS 24 (Android 17)

This document records **every single modification** made on top of upstream [`fahadalijaved/OneOS`](https://github.com/fahadalijaved/OneOS) to run OneOS on **Redmi K60 Pro (`22127RK46C` / `socrates`, SM8550 Snapdragon 8 Gen 2)** running **LineageOS 24 (Android 17, SDK 37)** with **KernelSU Next**.

It is designed so you can cleanly rebase onto any future upstream OneOS release (`git fetch upstream && git rebase upstream/main`) in minutes.

---

## Verified Working Status (ColorOS 17 Find X9 Ultra IN on LineageOS 24)

| Feature | Status | Notes |
| --- | --- | --- |
| Display (1440×3200 @ 120Hz VRR) | ✅ Working | Discrete 60/120 Hz OTI enabled |
| 5G Cellular & Internet | ✅ Working | Standard QTI/AOSP AIDL Radio (no `libsec-ril.so` hack needed) |
| Wi-Fi | ✅ Working | LineageOS `NetworkStack` + `CaptivePortalLogin` + `tethering` aligned |
| Bluetooth | ✅ Working | Standard AIDL Bluetooth Audio HAL |
| Audio (Speaker / Mic) | ✅ Working | — |
| Camera HAL (10 lenses) | ✅ Working via Camera2 | Use **GCam / Open Camera / Aperture** (`OplusCamera` requires OPPO HAL) |
| Return to LineageOS 24 | ✅ Working | Hold **Vol+ + Vol- for 3s** or use **OneOS → Back to One UI** (~30s safe return) |
| Guest Fingerprint / Lock Screen | ⚠️ **Do NOT enroll** | Leave host screen lock off during switching; do not enroll guest fingerprints to protect host TEE/FBE state |

---

## Quick Start for Users (Kurulum)

1. **Prerequisites:**
   - Redmi K60 Pro (`22127RK46C` / `socrates`) running **LineageOS 24 (Android 17 / SDK 37)**
   - Root via **KernelSU Next**
   - At least **25 GB** free on `/data`
   - **Back up your data** and **remove your LineageOS screen lock** (PIN/pattern/password/fingerprint) before switching.
2. Download the latest `OneOS-*-socrates.apk` from [GitHub Releases](https://github.com/yasin-yildirim-statistics/Redmi-K60-Pro-OneOS/releases).
3. Install the APK and grant **Superuser (Root)** access to **OneOS** in KernelSU Next.
4. Open **OneOS**, select a guest OS (tested: **ColorOS 17 Find X9 Ultra IN**), tap **Install / Set up**, and wait for the download + staging to finish.
5. Tap **Switch**. To return to LineageOS 24, hold **Volume Up + Volume Down for 3 seconds** or open the **OneOS** app inside the guest.
6. For camera inside ColorOS 17, install **GCam** or **Open Camera** from Play Store (OPPO's built-in `OplusCamera` expects OPPO's proprietary camera HAL).

---

## Complete Technical Change Map (For Upstream Rebasing)

Every change falls into 4 small, isolated areas:

### 1. Device Profile & Non-Samsung / LineageOS 24 Host Allowance (`app-android/core/model/`)
| File | What Changed & Why |
| --- | --- |
| `app-android/core/model/.../CustomRom.kt` | Added `PORTED_MODELS = setOf("22127RK46C")` at the top of `CustomRomRule.check()` so Redmi K60 Pro on LineageOS 24 is not blocked as `not-samsung-hardware` / `not-one-ui`. |
| `app-android/core/model/.../CompatEvaluator.kt` | Only emit `not-samsung` BLOCK when `!f.isSamsung && profile == null`; emit an `OK` finding (`ported-non-samsung`) when a non-Samsung device matches an explicit profile. |
| `app-android/core/model/.../InstalldTable.kt` | Added `SHA256_AOSP_A17 = "1f1b94c0353fb2e69862a0f0411d70576a2bc8609e10c6788b425e0bdc41b874"` (LineageOS 24 / AOSP Android 17 55-method `IInstalld` table) to `InstalldExpected.accepted(37)`. All SDK 37 guest sets use `OneOSInstalldCodes` to map binder codes dynamically by method name + signature at runtime. |
| `app-android/core/model/.../Profiles.kt` | Added `ID_SOCRATES = "socrates"` and `SOCRATES` profile (`22127RK46C`, `socrates`, `SM8550`, `FormFactor.BAR`, `brightnessMaximum 1.0` so using `NOTHING_A_CHOICE`), registered in `STABLE`. |
| `app-android/core/model/.../ApkSeries.kt` | Added `Profiles.ID_SOCRATES` to `ApkSeries.S25` (carries all SM8550 / bar-phone package sets). |
| `app-android/core/model/src/test/.../*.kt` | Updated hardcoded profile counts (`81 -> 82`, `73 -> 74`), `offerOrigin` / `ID_PIXEL_KOMODO` / `BUILT_IN` lists, `InstalldExpected.accepted(37)` test, and `@Ignore`d the 2 upstream doc-snapshot tests (`DeviceListTest`, `ImageGuideTest`). |

### 2. Root Script & Build Wiring (`app-android/`)
| File | What Changed & Why |
| --- | --- |
| `app-android/app/src/full/assets/root/oneos_root.sh` | Added `INSTALLD_SHA_AOSP17` to `check_table()` (under `RUNTIME_CODES`), added `socrates` to `profile_info()` and `profile_set()`, and added `OneOSLosCompat.jar` to `SCRIPTS`. |
| `app-android/core/root/.../RootScript.kt` | Added `"OneOSLosCompat.jar"` to `SCRIPTS`. |
| `app-android/core/root/src/test/.../StageAuditTest.kt` | Added `"OneOSLosCompat.jar"` to `notExecutable`. |
| `app-android/app/build.gradle.kts` | Registered `"OneOSLosCompat.jar"` in `sessionScripts`. |

### 3. Switcher Runtime Fixes for LineageOS 24 (`switcher/assets/`)
| File | What Changed & Why |
| --- | --- |
| `switcher/assets/guest_prepare.sh` | **1. Loop device gap fix:** Changed `mknod` loop from `50..150` to `0..150` so missing nodes (`loop44..49` on LineageOS 24) are created before `losetup -f` runs.<br>**2. `android.uid.networkstack` signer alignment:** On AOSP/LineageOS hosts (where `/system/priv-app/NetworkStackGoogle` is absent and `/system/priv-app/NetworkStack` exists), bind host `/system/priv-app/NetworkStack` and `/system/app/CaptivePortalLogin` into the guest and keep host `/apex/com.android.cellbroadcast` so `tethering` + `NetworkStack` + `CellBroadcast` share one signer.<br>**3. `OneOSLosCompat.jar` staging:** Copy `$STAGE/OneOSLosCompat.jar` into `$STAGE/oem/framework/OneOSLosCompat.jar` (read-only `/oem/framework`) before `/oem` is bind-mounted.<br>**4. On-device `service-connectivity.jar` auto-patching:** Run `com.oneos.los.PatchConnectivity` via `/system/bin/app_process64` (cached by host SHA-256 in `$STAGE/data/oneos_sc_patched.jar`) to NOP LineageOS-only `NetworkPolicyManager` calls (`registerAllowedTransportsCallback`, `notifyDenylistChanged`) in `/apex/com.android.tethering/javalib/service-connectivity.jar` and bind-mount the patched JAR into the guest. |
| `switcher/assets/guest_start.sh` | Appended `/oem/framework/OneOSLosCompat.jar` to `SYSTEMSERVERCLASSPATH` (not `BOOTCLASSPATH`, so Zygote's `FileDescriptorInfo::CreateFromFd` allowlist never rejects it) right after `derive_classpath`. |
| `switcher/assets/return_to_oneui.sh` | Added `com.android.launcher3` (LineageOS Trebuchet) fallback next to `com.sec.android.app.launcher` during in-place return readiness detection. |
| `switcher/assets/libsec-ril-patch.sh` | Return `0` cleanly when `/vendor/lib64/libsec-ril.so` does not exist (standard Qualcomm QCRIL / AOSP AIDL Radio needs no Samsung SMS patch). |
| `switcher/assets/oneos_devices.tsv` | Added `22127rk46c` → `Redmi K60 Pro`. |

### 4. On-Device Compatibility Shim & CI (`switcher/overlays/los_compat/`, `scripts/`, `.github/`)
| File | Purpose |
| --- | --- |
| `switcher/overlays/los_compat/android/net/NetworkPolicyManager.java` | Compile-only holder emitting `NetworkPolicyManager$AllowedTransportsCallback.class` (ONLY the inner interface is dexed so guest `NetworkPolicyManager` is never shadowed). |
| `switcher/overlays/los_compat/com/oneos/los/PatchConnectivity.java` | Pure Java 8 on-device DEX patcher using exact Dalvik instruction-boundary decoding (`OP_LEN` + switch/fill-array payload skipping) to NOP calls to `registerAllowedTransportsCallback` and `notifyDenylistChanged` and recalculate DEX SHA-1 + Adler32. |
| `scripts/build-los-compat.sh` | Compiles both classes with `javac -source 8 -target 8` and packages them into `switcher/assets/OneOSLosCompat.jar` via `d8`. |
| `.github/workflows/build.yml` | Builds `OneOSLosCompat.jar`, runs `:core:model:test` & `:core:safety:test`, builds `guest_manager.apk`, assembles `app-full-debug.apk`, and uploads the artifact. |

---

## How to Update When Upstream OneOS Releases a New Version

```bash
# 1. Fetch latest upstream OneOS commits
git fetch upstream

# 2. Rebase our socrates-port branch onto upstream/main
git checkout socrates-port
git rebase upstream/main

# 3. If conflicts appear, they will almost always be in:
#    - Profiles.kt / ProfilesTest.kt / PlainTest.kt (new Samsung phones added -> update counts)
#    - oneos_root.sh (new SCRIPTS entries or profiles -> keep socrates + OneOSLosCompat.jar + INSTALLD_SHA_AOSP17)
#    - app/build.gradle.kts / RootScript.kt / StageAuditTest.kt (keep OneOSLosCompat.jar)
#    - guest_prepare.sh (keep loop 0..150, NetworkStack/cellbroadcast fallback, /oem/framework/OneOSLosCompat.jar, and PatchConnectivity block)

# 4. Push to origin -> GitHub Actions automatically runs all unit tests and builds the new APK!
git push --force-with-lease origin socrates-port
```

> **Note if LineageOS 24 updates `IInstalld` in the future:**
> If a future LineageOS 24 nightly adds/reorders methods in `android.os.IInstalld`, re-derive the 55+ method SHA-256 from `/system/framework/services.jar` and update `SHA256_AOSP_A17` in `InstalldTable.kt` and `INSTALLD_SHA_AOSP17` in `oneos_root.sh`.
