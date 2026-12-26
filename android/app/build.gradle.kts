import javax.inject.Inject
import org.gradle.process.ExecOperations
import java.util.Properties

val appVersionName = rootProject.extra["appVersionName"] as String
val appVersionCode = rootProject.extra["appVersionCode"] as Int

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutLibraries)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.room3)
    alias(libs.plugins.protobuf)
//    alias(libs.plugins.hilt)
    id("kotlin-parcelize")
}

val localPropsFile = rootProject.file("local.properties")
val props = Properties().apply {
    if (localPropsFile.exists()) {
        localPropsFile.inputStream().use(::load)
    }
}

val releaseSigningAvailable = listOf(
    "RELEASE_STORE_FILE",
    "RELEASE_STORE_PASSWORD",
    "RELEASE_KEY_ALIAS",
    "RELEASE_KEY_PASSWORD"
).all { props[it]?.toString()?.isNotBlank() == true }

room3 {
    schemaDirectory("$projectDir/schemas")
}

protobuf {
    protoc {
        artifact = libs.protobuf.protoc.get().toString()
    }

    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java")
                create("kotlin")
            }
        }
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "kotlin.uuid.ExperimentalUuidApi",
            "kotlinx.coroutines.FlowPreview",
            "kotlinx.serialization.ExperimentalSerializationApi",
            "kotlinx.coroutines.ExperimentalCoroutinesApi",
            "dev.chrisbanes.haze.ExperimentalHazeApi",
            "com.google.accompanist.permissions.ExperimentalPermissionsApi"
        )
    }
}

android {
    sourceSets {
        getByName("main") {
            kotlin.srcDir("../shared/src/main/kotlin")
            res.directories += "../shared/src/main/res"
        }
        getByName("test").kotlin.srcDir("../shared/src/test/kotlin")
    }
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
    compileSdk = 37

    defaultConfig {
        applicationId = "me.kavishdevar.librepods"
        minSdk = 33
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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
        }
        debug {
            versionNameSuffix = "-debug"
        }
        // A release-equivalent local install with independent preferences, permissions and widgets.
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-foss-preview"
            signingConfig = signingConfigs.getByName("debug")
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
    sourceSets.getByName("foss").kotlin.srcDir("../shared/src/root/kotlin")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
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
    lint {
        checkDependencies = false
        checkGeneratedSources = false
    }

    ndkVersion = "30.0.14904198"

    flavorDimensions += "env"
}

dependencies {
    implementation(project(":core"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // Compose defaults to an Espresso release that still expects InputManager.getInstance().
    testImplementation(libs.androidx.espresso.core)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.accompanist.permissions)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.foundation.layout)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.annotations)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.materials)
    implementation(libs.haze.blur.material3)
    implementation(libs.haze.glass)
    implementation(libs.haze.glass.material3)
    implementation(libs.androidx.dynamicanimation)
    implementation(libs.androidx.compose.material.icons.core)
    add("playImplementation", libs.billing)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.foundation.layout)
    implementation(libs.aboutlibraries.compose)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.backdrop)
//    implementation(libs.hilt)
//    implementation(libs.hilt.compiler)
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    add("playImplementation", libs.play.review)
    add("playImplementation", libs.play.review.ktx)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.room3.runtime)
    ksp(libs.androidx.room3.compiler)
    implementation(libs.kotlinx.serialization.cbor)
    implementation(libs.protobuf.kotlin)
//    compileOnly(files("../../../framework-classes.jar"))
    implementation(libs.androidx.healthconnect.client)
    implementation(libs.materialKolor.material3)
}

aboutLibraries {
    export {
        prettyPrint = true
        excludeFields = listOf("generated")
        outputFile = file("src/main/res/raw/aboutlibraries.json")
    }
}

val releaseDir = rootProject.file("../release")

tasks.register<Copy>("collectReleaseArtifacts") {
    description = "Collects release APKs and AABs into a single directory."

    dependsOn(
        "assembleFossDebug",
        "assembleFossRelease",
        "bundlePlayRelease"
    )

    into(releaseDir)

    from(layout.buildDirectory.dir("outputs/apk/foss/release")) {
        include("*.apk")
        rename(
            ".*\\.apk",
            "LibrePods-FOSS-v${appVersionName}-${appVersionCode}-release.apk"
        )
    }

    from(layout.buildDirectory.dir("outputs/apk/foss/debug")) {
        include("*.apk")
        rename(
            ".*\\.apk",
            "LibrePods-FOSS-v${appVersionName}-${appVersionCode}-debug.apk"
        )
    }

    from(layout.buildDirectory.dir("outputs/bundle/playRelease")) {
        include("*.aab")
    }
}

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

val rustCrate = rootProject.layout.projectDirectory.dir("../android-legacy/app/src/main/rust")
androidComponents.beforeVariants(androidComponents.selector().withBuildType("preview")) { variant ->
    variant.enable = variant.productFlavors.any { it.second == "foss" }
}
androidComponents.onVariants { variant ->
    val buildRust = tasks.register<CompileRustCore>("build${cap(variant.name)}RustCore") {
        crate.set(rustCrate)
        profile.set(if (variant.buildType == "debug") "debug" else "release")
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
