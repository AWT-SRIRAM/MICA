# Third-Party Notices — MICA

**MICA** (`app.mica`) incorporates the following open-source libraries and runtime components:

---

## 1. LibVLC Android 3.7.7 — VideoLAN and contributors
- **Artifact**: `org.videolan.android:libvlc-all:3.7.7` (Maven Central)
- **License**: GNU Lesser General Public License 2.1 (`app/src/main/assets/licenses/LGPL-2.1.txt`)
- **Upstream**: https://code.videolan.org/videolan/libvlcjni
- **Published Sources**: https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.7/libvlc-all-3.7.7-sources.jar
- **Published Metadata**: https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.7/libvlc-all-3.7.7.pom

Matching source and POM archives are included in `third_party/` (JNI snapshot `0b8dc65efb203c86a0476bc337ddd99ecf1c0ef6`, VLC base `84177b2273abc5c4300234e6e18b55a4d2dd5a03`). The full application source and Gradle wrapper support relinking with a compatible replacement LibVLC AAR via `-PlocalVlcAar=...`.

---

## 2. AndroidX, Jetpack Compose & Room — Android Open Source Project
- **License**: Apache License 2.0 (`app/src/main/assets/licenses/Apache-2.0.txt`)
- **Source**: https://android.googlesource.com/platform/frameworks/support/

---

## 3. Kotlin & kotlinx.coroutines — JetBrains and contributors
- **License**: Apache License 2.0
- **Sources**: https://github.com/JetBrains/kotlin and https://github.com/Kotlin/kotlinx.coroutines

---

## 4. AndroidLiquidGlass (Backdrop) — Kyant0 and contributors
- **Artifact**: `io.github.kyant0:backdrop:1.0.0`
- **License**: Apache License 2.0 (`app/src/main/assets/licenses/Apache-2.0.txt`)
- **Source**: https://github.com/Kyant0/AndroidLiquidGlass

---

## 5. LLVM libc++ Runtime — LLVM Project contributors
- **License**: Apache License 2.0 with LLVM Exceptions (`third_party/LLVM-libcxx-LICENSE.txt` and `app/src/main/assets/licenses/LLVM-libcxx-LICENSE.txt`)
- **Source**: https://github.com/llvm/llvm-project/tree/main/libcxx
