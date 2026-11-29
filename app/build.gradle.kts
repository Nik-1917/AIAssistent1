import com.android.build.api.variant.BuildConfigField
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val openClProbeEnabled = providers.gradleProperty("assistantOpenClProbe").orNull == "true"

// UI-only APK updates can reuse a device's driver check. Changes to the shipped engine invalidate it.
val gpuRuntimeRevision = MessageDigest.getInstance("SHA-256").run {
    update(libs.versions.llamatik.get().toByteArray())
    val sources = fileTree("src/main") {
        include("cpp/CMakeLists.txt", "cpp/automatic_llama_jni.cpp", "cpp/gpu/**",
            "cpp/third_party/llama_api/*.h", "opencl/AndroidManifest.xml")
    }
    sources.files.sortedBy { it.invariantSeparatorsPath }.forEach { update(it.readBytes()) }
    digest().joinToString("") { "%02x".format(it) }
}

android {
    namespace = "com.example.aiassistent1"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.aiassistent1"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild { cmake {
            arguments += listOf("-DANDROID_STL=c++_shared",
                "-DASSISTANT_GGML_PREBUILT_DIR=${layout.buildDirectory.dir("llama-native-api").get().asFile.invariantSeparatorsPath}")
        } }
    }
    ndkVersion = "28.2.13676358"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }

    buildTypes {
        getByName("debug") {
            if (openClProbeEnabled) externalNativeBuild.cmake.arguments += "-DASSISTANT_OPENCL_DIAGNOSTIC=ON"
        }
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        compose = true
        aidl = true
    }
    // Khronos provides the link-time library. Android supplies the implementation at run time.
    packaging.jniLibs.excludes.add("**/libOpenCL.so")
    sourceSets {
        getByName("test").kotlin.directories.add("src/sharedTest/java")
        getByName("androidTest").kotlin.directories.add("src/sharedTest/java")
        // Analytic DSP fixtures belong only to test APKs, never the application assets.
        getByName("androidTest").assets.directories.add("src/test/resources/metric_kws")
    }
}

val hideOpenClDriverInDebug = providers.gradleProperty("assistantOpenClProbeHideDriver").orNull == "true"
androidComponents.onVariants { variant ->
    val debug = variant.buildType == "debug"
    val declaresOpenCl = !(debug && hideOpenClDriverInDebug)
    val revision = "${gpuRuntimeRevision}|${android.ndkVersion}|${variant.buildType}|$declaresOpenCl|${debug && openClProbeEnabled}"
    checkNotNull(variant.buildConfigFields).put("GPU_RUNTIME_REVISION", BuildConfigField("String", "\"$revision\"", null))
    if (declaresOpenCl) variant.sources.manifests.addStaticManifestFile("src/main/opencl/AndroidManifest.xml")
    if (debug && openClProbeEnabled) {
        variant.sources.manifests.addStaticManifestFile("src/openclProbe/AndroidManifest.xml")
        variant.sources.kotlin?.addStaticSourceDirectory("src/openclProbe/kotlin")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

val llamaNativeApi = configurations.create("llamaNativeApi")
dependencies {
    add(llamaNativeApi.name, "com.llamatik:library-android:${libs.versions.llamatik.get()}@aar")
}
abstract class PrepareLlamaNativeApi : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val artifacts: ConfigurableFileCollection
    @get:Input
    abstract val includeProbeLibraries: Property<Boolean>
    @get:OutputDirectory
    abstract val destination: DirectoryProperty
    @get:javax.inject.Inject
    abstract val archives: org.gradle.api.file.ArchiveOperations
    @get:javax.inject.Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun extract() {
        files.sync {
            from(archives.zipTree(artifacts.singleFile))
            include("jni/**/libggml-base.so")
            if (includeProbeLibraries.get()) include("jni/**/libggml.so", "jni/**/libggml-cpu.so", "jni/**/libllama.so")
            into(destination)
        }
    }
}
val prepareLlamaNativeApi = tasks.register<PrepareLlamaNativeApi>("prepareLlamaNativeApi") {
    artifacts.from(llamaNativeApi)
    includeProbeLibraries.set(openClProbeEnabled)
    destination.set(layout.buildDirectory.dir("llama-native-api"))
}
tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) {
        dependsOn(prepareLlamaNativeApi)
    }
}

dependencies {
    implementation(project(":calendar-core"))
    implementation(project(":calendar-storage-android"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.llamatik)
    implementation(files("libs/sherpa-onnx-1.13.4.aar"))
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    ksp(libs.androidx.room.compiler)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("org.json:json:20230227")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
