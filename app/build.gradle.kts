import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.mimic.vpn"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.mimic.vpn"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.1.11"
    }

    val signingKeystore = System.getenv("SIGNING_KEYSTORE")?.takeIf { it.isNotBlank() }
    val signingPassword = System.getenv("SIGNING_KEYSTORE_PASSWORD").orEmpty()
    val signingAlias = System.getenv("SIGNING_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "mimic"

    signingConfigs {
        if (signingKeystore != null) {
            create("stable") {
                storeFile = file(signingKeystore)
                storePassword = signingPassword
                keyAlias = signingAlias
                keyPassword = signingPassword
            }
        }
    }

    buildTypes {
        debug {
            if (signingKeystore != null) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
        release {
            isMinifyEnabled = false
            if (signingKeystore != null) {
                signingConfig = signingConfigs.getByName("stable")
            }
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Нативные клиенты протоколов запускаются как исполняемые файлы из nativeLibraryDir.
            useLegacyPackaging = true
            keepDebugSymbols += setOf("**/librovs.so", "**/libmimic-jorey.so", "**/libtots.so", "**/libmrtt.so", "**/libqwdtt.so")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        freeCompilerArgs.add("-Xannotation-default-target=param-property")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.webkit)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

// Скачивает и проверяет закреплённые ядра протоколов (RoVS) в app/src/main/jniLibs.
// В CI шаг выполняется явно до сборки; локально задача запускается автоматически,
// если файлов librovs.so ещё нет или они не совпадают с native/lock.json.
val fetchRovsCore by tasks.registering {
    group = "build"
    description = "Fetches pinned RoVS core binaries and verifies SHA-256/ELF"
    val script = rootProject.file("scripts/fetch-rovs-core.py")
    val lockFile = rootProject.file("native/lock.json")
    val targets = listOf("arm64-v8a", "armeabi-v7a", "x86_64").map {
        layout.projectDirectory.file("src/main/jniLibs/$it/librovs.so")
    }
    inputs.file(script)
    inputs.file(lockFile)
    outputs.files(targets)
    doLast {
        val python = listOf("python3", "python").firstOrNull { executable ->
            runCatching {
                ProcessBuilder(executable, "--version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor() == 0
            }.getOrDefault(false)
        } ?: error("Для загрузки ядра RoVS нужен Python 3 (python3 или python в PATH)")
        val process = ProcessBuilder(
            python,
            script.absolutePath,
            "--root",
            rootProject.projectDir.absolutePath,
        )
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("scripts/fetch-rovs-core.py завершился с кодом $exitCode")
        }
    }
}

// Скачивает и проверяет закреплённое ядро ToTS (tots-android-multiabi.zip) в
// app/src/main/jniLibs и лицензионные файлы в app/src/main/assets/licenses/tots.
val fetchTotsCore by tasks.registering {
    group = "build"
    description = "Fetches pinned ToTS core binaries and license files"
    val script = rootProject.file("scripts/fetch-tots-core.py")
    val lockFile = rootProject.file("native/lock.json")
    val targets = listOf("arm64-v8a", "armeabi-v7a", "x86_64").map {
        layout.projectDirectory.file("src/main/jniLibs/$it/libtots.so")
    }
    val licenses = listOf("LICENSE", "NOTICE", "JAZZ-SESSION-LICENSE", "illegal.lst").map {
        layout.projectDirectory.file("src/main/assets/licenses/tots/$it")
    }
    inputs.file(script)
    inputs.file(lockFile)
    outputs.files(targets + licenses)
    doLast {
        val python = listOf("python3", "python").firstOrNull { executable ->
            runCatching {
                ProcessBuilder(executable, "--version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor() == 0
            }.getOrDefault(false)
        } ?: error("Для загрузки ядра ToTS нужен Python 3 (python3 или python в PATH)")
        val process = ProcessBuilder(
            python,
            script.absolutePath,
            "--root",
            rootProject.projectDir.absolutePath,
        )
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("scripts/fetch-tots-core.py завершился с кодом $exitCode")
        }
    }
}

// Скачивает и проверяет закреплённое ядро MRTT (mrtt-android-19f623aa.zip) в
// app/src/main/jniLibs и лицензионные файлы в app/src/main/assets/licenses/mrtt.
val fetchMrttCore by tasks.registering {
    group = "build"
    description = "Fetches pinned MRTT core binaries and license files"
    val script = rootProject.file("scripts/fetch-mrtt-core.py")
    val lockFile = rootProject.file("native/lock.json")
    val targets = listOf("arm64-v8a", "armeabi-v7a", "x86_64").map {
        layout.projectDirectory.file("src/main/jniLibs/$it/libmrtt.so")
    }
    val licenses = listOf("MRTT-LICENSE", "MRTT-SOURCES.txt").map {
        layout.projectDirectory.file("src/main/assets/licenses/mrtt/$it")
    }
    inputs.file(script)
    inputs.file(lockFile)
    outputs.files(targets + licenses)
    doLast {
        val python = listOf("python3", "python").firstOrNull { executable ->
            runCatching {
                ProcessBuilder(executable, "--version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor() == 0
            }.getOrDefault(false)
        } ?: error("Для загрузки ядра MRTT нужен Python 3 (python3 или python в PATH)")
        val process = ProcessBuilder(
            python,
            script.absolutePath,
            "--root",
            rootProject.projectDir.absolutePath,
        )
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("scripts/fetch-mrtt-core.py завершился с кодом $exitCode")
        }
    }
}

// Скачивает и проверяет закреплённые ядра WDTT Plus / Soar / CSQTT и мост
// hev-socks5-tunnel (MIT) в app/src/main/jniLibs; лицензии — в assets/licenses.
val fetchProtocolCores by tasks.registering {
    group = "build"
    description = "Fetches pinned WDTT Plus / Soar / CSQTT cores and the hev bridge"
    val script = rootProject.file("scripts/fetch-protocol-cores.py")
    val lockFile = rootProject.file("native/lock.json")
    val targets = listOf("arm64-v8a", "armeabi-v7a", "x86_64").flatMap { abi ->
        listOf(
            "libwdttplus.so", "libsoar.so", "libcsqtt_transport.so", "libcsqttr.so",
            "libcsqtt_compat.so", "libcsqtt26.so", "libhev-socks5-tunnel.so",
        ).map { layout.projectDirectory.file("src/main/jniLibs/$abi/$it") }
    }
    val licenses = listOf(
        "wdttplus/WDTT-Plus-LICENSE",
        "soar/Soar-LICENSE",
        "csqtt/CSQTT-LICENSE",
        "csqtt/CSQTTR-LICENSE",
        "csqtt/CSQTT-Compat-LICENSE",
        "hev/hev-LICENSE.txt",
    ).map { layout.projectDirectory.file("src/main/assets/licenses/$it") }
    inputs.file(script)
    inputs.file(lockFile)
    outputs.files(targets + licenses)
    doLast {
        val python = listOf("python3", "python").firstOrNull { executable ->
            runCatching {
                ProcessBuilder(executable, "--version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor() == 0
            }.getOrDefault(false)
        } ?: error("Для загрузки ядер нужен Python 3 (python3 или python в PATH)")
        val process = ProcessBuilder(
            python,
            script.absolutePath,
            "--root",
            rootProject.projectDir.absolutePath,
        )
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("scripts/fetch-protocol-cores.py завершился с кодом $exitCode")
        }
    }
}


// Скачивает и проверяет закреплённое ядро Jorey (обёртка mimic-jorey,
// собранная в CI) в app/src/main/jniLibs; SHA-256 закреплены в native/lock.json.
val fetchJoreyCore by tasks.registering {
    group = "build"
    description = "Fetches pinned Jorey core binaries and verifies SHA-256/ELF"
    val script = rootProject.file("scripts/fetch-jorey-core.py")
    val lockFile = rootProject.file("native/lock.json")
    val targets = listOf("arm64-v8a", "armeabi-v7a", "x86_64").map {
        layout.projectDirectory.file("src/main/jniLibs/$it/libmimic-jorey.so")
    }
    inputs.file(script)
    inputs.file(lockFile)
    outputs.files(targets)
    doLast {
        val python = listOf("python3", "python").firstOrNull { executable ->
            runCatching {
                ProcessBuilder(executable, "--version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor() == 0
            }.getOrDefault(false)
        } ?: error("Для загрузки ядра Jorey нужен Python 3 (python3 или python в PATH)")
        val process = ProcessBuilder(
            python,
            script.absolutePath,
            "--root",
            rootProject.projectDir.absolutePath,
        )
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("scripts/fetch-jorey-core.py завершился с кодом $exitCode")
        }
    }
}

tasks.named("preBuild") {
    dependsOn(fetchRovsCore, fetchTotsCore, fetchMrttCore, fetchQwdttCore, fetchProtocolCores, fetchJoreyCore)
}

// Скачивает и проверяет закреплённое ядро qWDTT (qwdtt-android-19f623aa.zip) в
// app/src/main/jniLibs и лицензионный файл в app/src/main/assets/licenses/qwdtt.
val fetchQwdttCore by tasks.registering {
    group = "build"
    description = "Fetches pinned qWDTT core binaries and license files"
    val script = rootProject.file("scripts/fetch-qwdtt-core.py")
    val lockFile = rootProject.file("native/lock.json")
    val targets = listOf("arm64-v8a", "armeabi-v7a", "x86_64").map {
        layout.projectDirectory.file("src/main/jniLibs/$it/libqwdtt.so")
    }
    val licenses = listOf("qWDTT-LICENSE").map {
        layout.projectDirectory.file("src/main/assets/licenses/qwdtt/$it")
    }
    inputs.file(script)
    inputs.file(lockFile)
    outputs.files(targets + licenses)
    doLast {
        val python = listOf("python3", "python").firstOrNull { executable ->
            runCatching {
                ProcessBuilder(executable, "--version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor() == 0
            }.getOrDefault(false)
        } ?: error("Для загрузки ядра qWDTT нужен Python 3 (python3 или python в PATH)")
        val process = ProcessBuilder(
            python,
            script.absolutePath,
            "--root",
            rootProject.projectDir.absolutePath,
        )
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("scripts/fetch-qwdtt-core.py завершился с кодом $exitCode")
        }
    }
}
