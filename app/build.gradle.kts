import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val isPublicRelease = project.findProperty("publicRelease")?.toString()?.toBoolean() == true
fun localSecret(name: String): String {
    if (isPublicRelease) return ""
    val raw = localProps.getProperty(name)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(name.replace("MICA_", "MSPLAYER_"))?.takeIf { it.isNotBlank() }
        ?: System.getenv(name)?.takeIf { it.isNotBlank() }
        ?: System.getenv(name.replace("MICA_", "MSPLAYER_"))?.takeIf { it.isNotBlank() }
        ?: ""
    return raw.trim()
        .replace("\r", "")
        .replace("\n", "")
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
}

fun localSecretAny(vararg names: String): String {
    for (n in names) {
        val v = localSecret(n)
        if (v.isNotBlank()) return v
    }
    return ""
}

android {
    namespace = "app.mica"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.mica"
        minSdk = 26
        targetSdk = 36
        versionCode = (project.findProperty("VERSION_CODE")?.toString()?.toIntOrNull()) ?: 162
        versionName = (project.findProperty("VERSION_NAME")?.toString()?.takeIf { it.isNotBlank() }) ?: "1.2.0.2"
        ndk { abiFilters += (project.findProperty("testAbi")?.toString() ?: "arm64-v8a") }
        testInstrumentationRunner = "app.mica.SafeTestRunner"
        manifestPlaceholders["appLabel"] = "MICA"
        buildConfigField("String", "DEFAULT_GEMINI_KEY", "\"${localSecret("MICA_GEMINI_KEY")}\"")
        buildConfigField("String", "DEFAULT_GROQ_KEY", "\"${localSecret("MICA_GROQ_KEY")}\"")
        buildConfigField("String", "DEFAULT_DEEPGRAM_KEY", "\"${localSecret("MICA_DEEPGRAM_KEY")}\"")
        buildConfigField("String", "DEFAULT_CLOUDFLARE_TOKEN", "\"${localSecret("MICA_CLOUDFLARE_TOKEN")}\"")
        buildConfigField("String", "DEFAULT_OPENSUBTITLES_KEY", "\"${localSecret("MICA_OPENSUBTITLES_KEY")}\"")
        buildConfigField("String", "DEFAULT_SUBDL_KEY", "\"${localSecret("MICA_SUBDL_KEY")}\"")
        buildConfigField("String", "DEFAULT_SUBSOURCE_KEY", "\"${localSecret("MICA_SUBSOURCE_KEY")}\"")
        buildConfigField("String", "DEFAULT_WYZIE_KEY", "\"${localSecret("MICA_WYZIE_KEY")}\"")
        buildConfigField("String", "DEFAULT_TMDB_KEY", "\"${localSecret("MICA_TMDB_KEY")}\"")
        buildConfigField("String", "DEFAULT_HF_TOKEN", "\"${localSecretAny("MICA_HF_TOKEN", "HF_TOKEN")}\"")
        buildConfigField("String", "DEFAULT_MICA_API_TOKEN", "\"${localSecretAny("MICA_API_TOKEN", "MSPLAYER_MICA_API_TOKEN")}\"")
        buildConfigField("String", "AI_TOTP_SECRET", "\"${localSecretAny("MICA_AI_TOTP_SECRET", "MSPLAYER_AI_TOTP_SECRET", "AI_TOTP_SECRET")}\"")
        val pasteBaseUrl = (localProps.getProperty("MICA_PASTE_BASE_URL") ?: System.getenv("MICA_PASTE_BASE_URL") ?: "https://mica-paste.tgbsri2006.workers.dev").trim().ifBlank { "https://mica-paste.tgbsri2006.workers.dev" }.replace("\"", "\\\"")
        buildConfigField("String", "MICA_PASTE_BASE_URL", "\"$pasteBaseUrl\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    packaging { jniLibs.useLegacyPackaging = false; resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    signingConfigs {
        getByName("debug") {
            val dbg = System.getenv("MICA_DEBUG_KEYSTORE")
            if (!dbg.isNullOrBlank() && file(dbg).exists()) {
                storeFile = file(dbg)
            } else if (rootProject.file("debug.keystore").exists()) {
                storeFile = rootProject.file("debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        val ks = (System.getenv("MICA_KEYSTORE") ?: System.getenv("MSPLAYER_KEYSTORE"))?.takeIf { it.isNotBlank() }
        val pass = (System.getenv("MICA_STORE_PASSWORD") ?: System.getenv("MSPLAYER_STORE_PASSWORD"))?.takeIf { it.isNotBlank() }
        if (ks != null && pass != null && file(ks).exists()) create("localTest") {
            storeFile = file(ks)
            storePassword = pass
            keyAlias = "mica"
            keyPassword = pass
        }
    }
    buildTypes {
        debug { manifestPlaceholders["appLabel"] = "MICA" }
        release {
            manifestPlaceholders["appLabel"] = "MICA"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("localTest") ?: signingConfigs.getByName("debug")
        }
    }
    lint { abortOnError = true }
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.fragment:fragment-ktx:1.8.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation("io.github.kyant0:backdrop:1.0.0")
    implementation("androidx.room:room-runtime:2.7.1")
    annotationProcessor("androidx.room:room-compiler:2.7.1")
    if(project.findProperty("localVlcAar") != null) {
        implementation(files(project.property("localVlcAar")))
        implementation("androidx.legacy:legacy-support-v4:1.0.0")
    } else implementation("org.videolan.android:libvlc-all:3.7.7")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
