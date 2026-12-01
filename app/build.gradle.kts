import io.gitlab.arturbosch.detekt.Detekt

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.detekt)
}

// The one place to bump before a release: versionCode follows (1.2.3 -> 10203).
val appVersion = "0.14.2"

android {
    namespace = "me.jstephan.iptv"
    compileSdk = 36

    defaultConfig {
        applicationId = "me.jstephan.iptv"
        // Android 8 and later, phones, tablets and Android TV.
        minSdk = 26
        targetSdk = 36
        versionName = appVersion
        versionCode = appVersion.split(".").map(String::toInt).let { (major, minor, patch) ->
            major * 10_000 + minor * 100 + patch
        }
    }

    // Release signing from the environment (CI secrets); without it, release builds use the debug key.
    val keystore = System.getenv("SIGNING_KEYSTORE")?.let(::file)?.takeIf { it.exists() }
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = keystore
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    // One APK per processor: VLC's native libraries for all four would make one APK of over 100 MB. The Play bundle is
    // split by Google Play already. arm64-v8a: recent phones and TVs; armeabi-v7a: most Android TV boxes; x86_64: emulators.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = false
        sarifReport = true
        // Dead resources fail the build, not just warn.
        error += "UnusedResources"
        // Spanish and German come later; version checks are Renovate's job, not lint's.
        disable += setOf("MissingTranslation", "GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    source.setFrom("src/main/java", "src/test/java")
    parallel = true
}

tasks.withType<Detekt>().configureEach {
    jvmTarget = "17"
    reports {
        sarif.required.set(true)
        html.required.set(false)
        xml.required.set(false)
        txt.required.set(false)
        md.required.set(false)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)
    implementation(libs.play.services.auth)
    implementation(libs.cast.framework)
    implementation(libs.mediarouter)
    implementation(libs.appcompat)
    implementation(libs.tvprovider)
    implementation(libs.window)
    implementation(libs.serialization.json)
    implementation(libs.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.okhttp.doh)
    // Only its streaming JsonReader: catalogs of 100,000 entries are read without building a JSON tree.
    implementation(libs.gson)
    // The fallback guide is served as .xz (100 MB of XML unpacked): read as a stream.
    implementation(libs.xz)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    // Streams Media3 can't play (some MPEG-TS, codecs), and audio delay: VLC.
    implementation(libs.libvlc)
    testImplementation(libs.junit)
    detektPlugins(libs.detekt.formatting)
}
