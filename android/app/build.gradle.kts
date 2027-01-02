import java.net.URI
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.autolyrics.web"
    compileSdk = 35

    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.autolyrics.web"
        minSdk = 29
        ndk {
            // FFmpeg LGPL integrado solo existe para arm64-v8a (API 29+)
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                // libavcodec.so enlaza libc++_shared.so del NDK
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
        targetSdk = 35
        versionCode = 4
        versionName = "4.0"
    }

    buildTypes {
        release {
            // V4: release optimizada (debug sigue sin minificar).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// FFmpeg LGPL: descarga el release público de ffmpeg-android-build y deja
// headers en src/main/cpp/ffmpeg/include y las .so en src/main/jniLibs.
// avcodec/avformat/avutil/swresample (paquete LGPL sin libzmq).
val ffmpegZipUrl =
    "https://github.com/Avielolv/ffmpeg-android-build/releases/download/" +
        "ffmpeg-lgpl-n9.1-arm64-v8a/ffmpeg-lgpl-n9.1-arm64-v8a.zip"

val fetchFfmpeg by tasks.registering {
    val marker = layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/libavcodec.so")
    outputs.file(marker)
    doLast {
        if (marker.asFile.exists()) return@doLast
        val zipFile = layout.buildDirectory.file("ffmpeg-lgpl.zip").get().asFile
        zipFile.parentFile.mkdirs()
        URI(ffmpegZipUrl).toURL().openStream().use { input ->
            zipFile.outputStream().use { input.copyTo(it) }
        }
        val wantedLibs = setOf("libavcodec.so", "libavformat.so", "libavutil.so", "libswresample.so")
        ZipInputStream(zipFile.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                val target = when {
                    name.startsWith("lib/") && name.substringAfter("lib/") in wantedLibs ->
                        layout.projectDirectory.file(
                            "src/main/jniLibs/arm64-v8a/" + name.substringAfter("lib/")
                        ).asFile
                    name.startsWith("include/") ->
                        layout.projectDirectory.file("src/main/cpp/ffmpeg/$name").asFile
                    name == "LICENSE-LGPL.txt" ->
                        layout.projectDirectory.file("src/main/assets/FFMPEG-LICENSE.txt").asFile
                    else -> null
                }
                if (target != null && !entry.isDirectory) {
                    target.parentFile.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
                entry = zip.nextEntry
            }
        }
        check(marker.asFile.exists()) { "fetchFfmpeg: no llegó libavcodec.so" }
    }
}

tasks.named("preBuild") { dependsOn(fetchFfmpeg) }

// V4: el workflow solo corre assembleDebug; enganchar las unitarias a
// esa tarea hace que CI las ejecute sin modificar el workflow.
tasks.matching { it.name == "assembleDebug" }.configureEach { dependsOn("testDebugUnitTest") }

// V4 diagnóstico CI: vuelca fallos de unitarias como anotaciones ::error::
// (los logs de Actions no son legibles sin autenticación).
val reportTestFailures by tasks.registering {
    doLast {
        val dir = layout.buildDirectory.dir("test-results/testDebugUnitTest").get().asFile
        dir.listFiles { f -> f.name.endsWith(".xml") }?.forEach { f ->
            val text = f.readText()
            Regex("""<failure message="([^"]*)"""").findAll(text).forEach { m ->
                println("::error title=UnitTest::" + m.groupValues[1].take(400))
            }
            Regex("""<error message="([^"]*)"""").findAll(text).forEach { m ->
                println("::error title=UnitTest::" + m.groupValues[1].take(400))
            }
        }
    }
}
tasks.matching { it.name == "testDebugUnitTest" }.configureEach { finalizedBy(reportTestFailures) }

// V4 diagnóstico CI: la causa raíz de un fallo de compilación también
// como anotación ::error:: (mismo motivo que reportTestFailures).
gradle.buildFinished(org.gradle.api.Action<org.gradle.BuildResult> { result ->
    var cause: Throwable? = result.failure
    while (cause != null) {
        val msg = (cause.message ?: cause.javaClass.name).replace("\n", "%0A")
        println("::error title=BuildFailure::" + msg.take(900))
        cause = cause.cause
    }
})
