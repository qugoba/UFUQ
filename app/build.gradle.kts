import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import com.android.build.api.variant.FilterConfiguration
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.zip.ZipEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile

buildscript {
    dependencies {
        // Rewrites libffmpeg.zip.so for 16 KB pages (end of this file).
        classpath(libs.commons.compress)
    }
}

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
        isCoreLibraryDesugaringEnabled = true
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
    implementation(libs.newpipe.extractor)
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.work.testing)
}

// ---- 16 KB page size: replace libwebp inside FFmpeg (docs/SPEC.md §5A) ----------------------
//
// youtubedl-android 0.18.1 ships 4 KB-aligned libwebp libraries inside libffmpeg.zip.so, so FFmpeg
// crashes in the linker on 16 KB-page devices. libavcodec needs only libwebp.so and libwebpmux.so,
// for WebP encoders Ufuq never uses. The build compiles 16 KB-aligned stand-ins from
// native/webp-stub with the NDK and swaps them into the merged libffmpeg.zip.so, dropping the other
// three libraries (libwebpdecoder, libwebpdemux, libsharpyuv), which only libwebp itself needs.

/** Compiles native/webp-stub into libwebp.so and libwebpmux.so for every ABI the AARs ship. */
@CacheableTask
abstract class BuildWebpStubs : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: DirectoryProperty

    @get:Internal
    abstract val ndkDirectory: DirectoryProperty

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun build() {
        val os = System.getProperty("os.name").lowercase()
        val host = when {
            os.contains("windows") -> "windows-x86_64"
            os.contains("mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val clang = ndkDirectory.get().file(
            "toolchains/llvm/prebuilt/$host/bin/clang" + if (os.contains("windows")) ".exe" else "",
        ).asFile
        check(clang.isFile) { "NDK ${ndkVersion.get()} clang not found at $clang" }
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val targets = mapOf(
            "arm64-v8a" to "aarch64-linux-android",
            "armeabi-v7a" to "armv7a-linux-androideabi",
            "x86" to "i686-linux-android",
            "x86_64" to "x86_64-linux-android",
        )
        for ((abi, triple) in targets) {
            for ((library, source) in listOf("libwebp.so" to "webp.c", "libwebpmux.so" to "webpmux.c")) {
                val target = File(out, "$abi/$library").apply { parentFile.mkdirs() }
                execOperations.exec {
                    commandLine(
                        clang, "--target=$triple${minSdk.get()}", "-shared", "-fPIC", "-O2",
                        "-Wall", "-Wextra", "-Werror", "-s",
                        "-Wl,-soname,$library", "-Wl,-z,max-page-size=16384", "-Wl,--build-id=sha1",
                        "-o", target, sources.get().file(source).asFile,
                    )
                }
            }
        }
    }
}

/**
 * Last step of merge<Variant>NativeLibs: rewrites each merged libffmpeg.zip.so with the stubs.
 * Every other entry is copied raw, so the Unix symlink entries youtubedl-android's ZipUtils relies
 * on are kept. The new archive has a different size, which makes the library unpack it again after
 * an app update.
 */
class SwapWebpInFfmpeg(private val stubs: Provider<Directory>) : Action<Task> {
    private val dropped = Regex("""usr/lib/lib(webp|webpdecoder|webpdemux|webpmux|sharpyuv)\.so(\..+)?""")
    private val replaced = mapOf("usr/lib/libwebp.so" to "libwebp.so", "usr/lib/libwebpmux.so" to "libwebpmux.so")
    private val goneLibraries = listOf("libwebpdecoder.so", "libwebpdemux.so", "libsharpyuv.so")

    // The libwebp functions libavcodec imports, all exported by native/webp-stub.
    private val stubbedSymbols = setOf(
        "WebPAnimEncoderAdd", "WebPAnimEncoderAssemble", "WebPAnimEncoderDelete",
        "WebPAnimEncoderNewInternal", "WebPAnimEncoderOptionsInitInternal", "WebPCleanupTransparentArea",
        "WebPConfigInitInternal", "WebPEncode", "WebPFree", "WebPMemoryWrite", "WebPMemoryWriterClear",
        "WebPMemoryWriterInit", "WebPPictureFree", "WebPPictureInitInternal", "WebPValidateConfig",
    )
    private val webpSymbol = Regex("\u0000(WebP[A-Za-z]+)\u0000")

    override fun execute(task: Task) {
        val zips = task.outputs.files.asFileTree.matching { include("**/libffmpeg.zip.so") }.files
        for (zip in zips) {
            val abi = zip.parentFile.name
            val stubDir = stubs.get().dir(abi).asFile
            check(stubDir.isDirectory) { "No WebP stubs built for $abi" }
            swap(zip, abi, stubDir)
            task.logger.lifecycle("16 KB: replaced libwebp in $abi/libffmpeg.zip.so")
        }
    }

    private fun swap(zip: File, abi: String, stubDir: File) {
        val upstreamChanged = "youtubedl-android's FFmpeg package changed; re-check docs/SPEC.md §5A"
        val temp = File(zip.path + ".tmp")
        ZipFile.builder().setFile(zip).get().use { source ->
            val entries = source.entriesInPhysicalOrder.toList()
            val drop = entries.filter { dropped.matches(it.name) }
            check(drop.map { it.name }.containsAll(replaced.keys) && drop.none { it.isUnixSymlink }) {
                "$abi/libffmpeg.zip.so: libwebp entries not as expected. $upstreamChanged"
            }
            ZipArchiveOutputStream(temp).use { out ->
                for (entry in entries) {
                    if (dropped.matches(entry.name)) continue
                    if (!entry.isDirectory && !entry.isUnixSymlink) {
                        val text = source.getInputStream(entry).use { it.readBytes() }.toString(Charsets.ISO_8859_1)
                        if (text.startsWith("\u007fELF")) {
                            goneLibraries.firstOrNull { text.contains("\u0000$it\u0000") }?.let {
                                error("$abi ${entry.name} needs $it, which the 16 KB swap removes. $upstreamChanged")
                            }
                            val missing = webpSymbol.findAll(text).map { it.groupValues[1] }.toSet() - stubbedSymbols
                            check(missing.isEmpty()) {
                                "$abi ${entry.name} uses libwebp functions the stubs lack: $missing. $upstreamChanged"
                            }
                        }
                    }
                    source.getRawInputStream(entry).use { out.addRawArchiveEntry(entry, it) }
                }
                for ((name, library) in replaced) {
                    val original = entries.first { it.name == name }
                    val entry = ZipArchiveEntry(name).apply {
                        unixMode = original.unixMode
                        time = original.time
                        method = ZipEntry.DEFLATED
                    }
                    out.putArchiveEntry(entry)
                    File(stubDir, library).inputStream().use { it.copyTo(out) }
                    out.closeArchiveEntry()
                }
            }
        }
        Files.move(temp.toPath(), zip.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

android {
    ndkVersion = libs.versions.ndk.get()
}

val webpStubs = tasks.register<BuildWebpStubs>("buildWebpStubs") {
    sources.set(rootProject.layout.projectDirectory.dir("native/webp-stub"))
    ndkDirectory.set(androidComponents.sdkComponents.ndkDirectory)
    ndkVersion.set(libs.versions.ndk)
    minSdk.set(libs.versions.minSdk.get().toInt())
    outputDir.set(layout.buildDirectory.dir("intermediates/webp-stub"))
}

tasks.named { it.matches(Regex("merge\\w*NativeLibs")) }.configureEach {
    inputs.files(webpStubs).withPropertyName("webpStubs").withPathSensitivity(PathSensitivity.RELATIVE)
    // Bump when SwapWebpInFfmpeg changes, so cached merge outputs are not reused.
    inputs.property("swapWebpInFfmpeg", 1)
    doLast(SwapWebpInFfmpeg(webpStubs.flatMap { it.outputDir }))
}
