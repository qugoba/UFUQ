import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import com.android.build.api.variant.FilterConfiguration
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

/**
 * Copies a variant's per-ABI APKs as `ufuq-v<version>-<abi>.apk` (debug builds add `-debug`), the
 * names Obtainium and GitHub Releases expect. AGP 9 no longer lets the build rename its own outputs.
 */
abstract class CopyNamedApks : DefaultTask() {
    @get:InputFiles
    abstract val apkFolder: DirectoryProperty

    @get:Internal
    abstract val loader: Property<BuiltArtifactsLoader>

    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val suffix: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val artifacts = loader.get().load(apkFolder.get()) ?: error("No APKs in ${apkFolder.get()}")
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        artifacts.elements.forEach { apk ->
            val abi = apk.filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier ?: "universal"
            val target = File(out, "ufuq-v${versionName.get()}-$abi${suffix.get()}.apk")
            File(apk.outputFile).copyTo(target, overwrite = true)
            logger.lifecycle("APK: ${target.relativeTo(project.rootDir)}")
        }
    }
}

// GitHub Releases are signed with the developer's key from keystore.properties (never committed):
// storeFile, storePassword, keyAlias, keyPassword. Without it the release APKs are unsigned, which is
// what F-Droid wants (it builds and signs them itself). `-Pufuq.debugSignedRelease=true` signs a
// release build with the debug key, only to try R8 builds on a phone.
val releaseKeystore: Properties? = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}
val debugSignedRelease = providers.gradleProperty("ufuq.debugSignedRelease").orNull == "true"

android {
    namespace = "io.github.nawat_org.ufuq"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "io.github.nawat_org.ufuq"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // One APK per ABI so each device only gets its own Python/FFmpeg/QuickJS binaries (§5A).
    // The youtubedl-android AARs also ship x86; it is intentionally not included.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    // Native yt-dlp/FFmpeg/QuickJS binaries are executed from nativeLibraryDir, so they must be
    // extracted at install time (replaces the deprecated android:extractNativeLibs="true").
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // These are ZIP archives named .so; stripping them only produces llvm-strip errors.
            keepDebugSymbols += "**/*.zip.so"
        }
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore.getProperty("storeFile"))
                storePassword = releaseKeystore.getProperty("storePassword")
                keyAlias = releaseKeystore.getProperty("keyAlias")
                keyPassword = releaseKeystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                releaseKeystore != null -> signingConfigs.getByName("release")
                debugSignedRelease -> signingConfigs.getByName("debug")
                else -> null
            }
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

    // F-Droid rejects the encrypted Google dependency-info block.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// `./gradlew copyReleaseApks` (or copyDebugApks) puts named APKs in app/build/outputs/named-apk/.
androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        tasks.register<CopyNamedApks>("copy${name}Apks") {
            group = "build"
            description = "Copies the ${variant.name} APKs as ufuq-v<version>-<abi>.apk."
            apkFolder.set(variant.artifacts.get(SingleArtifact.APK))
            loader.set(variant.artifacts.getBuiltArtifactsLoader())
            versionName.set(variant.outputs.first().versionName.map { it ?: "0" })
            // Unsigned or debug-signed release APKs say so, so they're never published by mistake.
            suffix.set(
                when {
                    variant.buildType != "release" -> "-${variant.buildType}"
                    releaseKeystore != null -> ""
                    debugSignedRelease -> "-debugsigned"
                    else -> "-unsigned"
                },
            )
            outputDir.set(layout.buildDirectory.dir("outputs/named-apk/${variant.name}"))
        }
    }
}

// Room writes each schema version here so migrations can be reviewed and tested.
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    // JsonElement API only, so the serialization compiler plugin is not needed.
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.tink.android)
    implementation(libs.androidx.biometric)

    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
    implementation(libs.youtubedl.aria2c)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.work.testing)
}
