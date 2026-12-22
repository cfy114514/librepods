import java.util.Properties
import javax.inject.Inject
import org.gradle.process.ExecOperations

val appVersionName = "1.0.6-airpods5.8-preview.3"

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutLibraries)
//    alias(libs.plugins.hilt)
    id("kotlin-parcelize")
}

val localPropsFile = rootProject.file("local.properties")
val props = Properties().apply {
    if (localPropsFile.exists()) {
        load(localPropsFile.inputStream())
    }
}

val releaseSigningAvailable = listOf(
    "RELEASE_STORE_FILE",
    "RELEASE_STORE_PASSWORD",
    "RELEASE_KEY_ALIAS",
    "RELEASE_KEY_PASSWORD"
).all { props[it]?.toString()?.isNotBlank() == true }

kotlin {
    compilerOptions {
        optIn.add(
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi"
        )
    }
}

android {
    signingConfigs {
        if (releaseSigningAvailable) {
            create("release") {
                storeFile = file(props["RELEASE_STORE_FILE"] as String)
                storePassword = props["RELEASE_STORE_PASSWORD"] as String
                keyAlias = props["RELEASE_KEY_ALIAS"] as String
                keyPassword = props["RELEASE_KEY_PASSWORD"] as String
            }
        }
    }
    namespace = "me.kavishdevar.librepods"
    // API 37 is published as platforms;android-37.0, including the minor version.
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }

    defaultConfig {
        applicationId = "me.kavishdevar.librepods"
        targetSdk = 37
        versionCode = 73
        versionName = appVersionName
    }
    buildTypes {
        release {
            // This APK is also loaded as an Xposed module. Its entrypoint, JNI
            // bridge, reflection hooks, and android.resource URIs cross process
            // boundaries, so shrinking must not change the runtime surface.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"
            )
            externalNativeBuild {
                cmake {
                    arguments += "-DCMAKE_BUILD_TYPE=Release"
                }
            }
            if (releaseSigningAvailable) {
                signingConfig = signingConfigs.getByName("release")
            }
            defaultConfig {
                minSdk = 33
            }
        }
        debug {
            if (releaseSigningAvailable) {
                signingConfig = signingConfigs.getByName("release")
            }
            versionNameSuffix = "-debug"
            defaultConfig {
                minSdk = 33
            }
        }
    }
    productFlavors {
        create("foss") {
            dimension = "env"
            buildConfigField("Boolean", "PLAY_BUILD", "false")
        }
        create("play") {
            dimension = "env"
            buildConfigField("Boolean", "PLAY_BUILD", "true")
            versionNameSuffix = "-play"
            minSdk = 36
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        viewBinding = true
        buildConfig = true
    }
    androidResources {
        generateLocaleConfig = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    sourceSets {
        getByName("main") {
            res.directories += "src/main/res-apple"
            kotlin.srcDir("../../android/shared/src/main/kotlin")
            kotlin.srcDir("../../android/shared/src/root/kotlin")
            res.directories += "../../android/shared/src/main/res"
        }
        getByName("test").kotlin.srcDir("../../android/shared/src/test/kotlin")
    }

    ndkVersion = "30.0.14904198"

    flavorDimensions += "env"
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.accompanist.permissions)
    implementation(libs.androidx.compose.ui.text.google.fonts)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.annotations)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.haze)
    implementation(libs.haze.materials)
    implementation(libs.androidx.dynamicanimation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.billing)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.foundation.layout)
    implementation(libs.aboutlibraries)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.backdrop)
//    implementation(libs.hilt)
//    implementation(libs.hilt.compiler)
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    implementation(libs.play.review)
    implementation(libs.play.review.ktx)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigationevent)
}

aboutLibraries {
    export {
        prettyPrint = true
        excludeFields = listOf("generated")
        outputFile = file("src/main/res/raw/aboutlibraries.json")
    }
}

val rootModuleDir = rootProject.file("../root-module-manual")
val releaseDir = rootProject.file("../release")

fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

/** Build Cargo's JNI library for a packaged Android ABI or for JVM unit tests. */
abstract class CompileRustCore : DefaultTask() {
    @get:Internal abstract val crate: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    val sources get() = crate.asFileTree.matching { exclude("target/**") }
    @get:Input abstract val profile: Property<String>
    @get:Input abstract val cargo: Property<String>
    @get:Input @get:Optional abstract val androidApi: Property<Int>
    @get:Input @get:Optional abstract val ndkVersion: Property<String>
    @get:Internal abstract val ndk: DirectoryProperty
    @get:LocalState abstract val cargoTarget: DirectoryProperty
    @get:OutputDirectory abstract val libraries: DirectoryProperty
    @get:Inject abstract val processes: ExecOperations

    @TaskAction fun buildLibraries() {
        val targetDir = cargoTarget.get().asFile
        val output = libraries.get().asFile
        val args = mutableListOf(cargo.get(), "rustc", "--locked", "--lib", "--target-dir", targetDir.path)
        if (profile.get() == "release") args.add("--release")

        fun compile(extra: List<String>, source: File, destination: File) {
            processes.exec {
                workingDir(crate.get().asFile)
                commandLine(args + extra)
            }
            destination.parentFile.mkdirs()
            source.copyTo(destination, overwrite = true)
        }

        if (!androidApi.isPresent) {
            val library = System.mapLibraryName("librepods_core")
            compile(emptyList(), targetDir.resolve("${profile.get()}/$library"), output.resolve(library))
            return
        }

        // Each NDK distribution ships one host toolchain, including universal macOS binaries.
        val prebuilt = ndk.dir("toolchains/llvm/prebuilt").get().asFile.listFiles().orEmpty().single { it.isDirectory }
        val clang = prebuilt.resolve("bin").listFiles().orEmpty().single { it.name == "clang" || it.name == "clang.exe" }
        val targets = mapOf(
            "arm64-v8a" to "aarch64-linux-android",
            "armeabi-v7a" to "armv7-linux-androideabi",
            "x86" to "i686-linux-android",
            "x86_64" to "x86_64-linux-android"
        )
        for ((abi, target) in targets) {
            val clangTarget = if (abi == "armeabi-v7a") "armv7a-linux-androideabi" else target
            val extra = listOf("--target", target, "--", "-C", "linker=${clang.path}",
                "-C", "link-arg=--target=$clangTarget${androidApi.get()}",
                "-C", "link-arg=-Wl,-z,max-page-size=16384")
            val library = "liblibrepods_core.so"
            compile(extra, targetDir.resolve("$target/${profile.get()}/$library"), output.resolve("$abi/$library"))
        }
    }
}

// Resolve from the invoking environment even if the daemon predates Rust setup.
val cargoExecutable = providers.environmentVariable("CARGO").orElse(
    providers.environmentVariable("PATH").map { path ->
        path.split(File.pathSeparator).asSequence()
            .flatMap { dir -> sequenceOf(File(dir, "cargo"), File(dir, "cargo.exe")) }
            .firstOrNull { it.isFile && it.canExecute() }?.absolutePath ?: "cargo"
    }
)
tasks.withType<CompileRustCore>().configureEach { cargo.set(cargoExecutable) }

val rustCrate = layout.projectDirectory.dir("src/main/rust")
androidComponents.onVariants { variant ->
    val buildRust = tasks.register<CompileRustCore>("build${cap(variant.name)}RustCore") {
        crate.set(rustCrate)
        profile.set(if (variant.buildType == "release") "release" else "debug")
        androidApi.set(variant.minSdk.apiLevel)
        ndkVersion.set(android.ndkVersion)
        ndk.set(androidComponents.sdkComponents.ndkDirectory)
        cargoTarget.set(layout.buildDirectory.dir("rust/${variant.name}/target"))
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildRust, CompileRustCore::libraries)
}

val rustHostLibraries = layout.buildDirectory.dir("rust/host/libraries")
val buildHostRustCore = tasks.register<CompileRustCore>("buildHostRustCore") {
    crate.set(rustCrate)
    profile.set("debug")
    cargoTarget.set(layout.buildDirectory.dir("rust/host/target"))
    libraries.set(rustHostLibraries)
}
tasks.withType<Test>().configureEach {
    inputs.files(buildHostRustCore.flatMap { it.libraries }).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("java.library.path", rustHostLibraries.get().asFile.path + File.pathSeparator + System.getProperty("java.library.path"))
}

fun registerRootModuleZipTask(
    name: String,
    flavor: String,
    buildType: String
) = tasks.register<Zip>(name) {

    val variantTask = "assemble${cap(flavor)}${cap(buildType)}"
    dependsOn(variantTask)

    val apkPath = "outputs/apk/$flavor/$buildType/app-$flavor-$buildType.apk"

    from(rootModuleDir)

    duplicatesStrategy = DuplicatesStrategy.WARN

    from(layout.buildDirectory.file(apkPath)) {
        into("system/priv-app/LibrePods")
        rename { "LibrePods.apk" }
    }

    delete(layout.buildDirectory.dir("outputs/rootModuleZips"))

    archiveFileName.set("LibrePods-FOSS-v$appVersionName-$buildType.zip")
    destinationDirectory.set(layout.buildDirectory.dir("outputs/rootModuleZips"))
}

val zipRelease = registerRootModuleZipTask(
    "zipReleaseModule",
    "foss",
    "release"
)

val zipDebug = registerRootModuleZipTask(
    "zipDebugModule",
    "foss",
    "debug"
)

val collect = tasks.register<Copy>("collectReleaseArtifacts") {

    dependsOn(
        zipRelease,
        zipDebug,
        "bundlePlayRelease"
    )

    into(releaseDir)

    from(layout.buildDirectory.dir("outputs/apk/foss/release")) {
        include("*.apk")
        rename(".*", "LibrePods-FOSS-v$appVersionName-release.apk")
    }

    from(layout.buildDirectory.dir("outputs/apk/foss/debug")) {
        include("*.apk")
        rename(".*", "LibrePods-FOSS-v$appVersionName-debug.apk")
    }

    from(layout.buildDirectory.dir("outputs/bundle/playRelease")) {
        include("*.aab")
    }

    from(layout.buildDirectory.dir("outputs/rootModuleZips")) {
        include("*.zip")
    }
}

tasks.register("packageReleaseArtifacts") {
    dependsOn(collect)
}
