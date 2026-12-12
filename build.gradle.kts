import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.3.10"
    id("org.jetbrains.compose") version "1.12.2"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.10"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.10"
}

// Версию поднимает scripts/release.sh; приложение сравнивает её с последним релизом на GitHub
val appVersion = "0.2.7"

// The VK client parameter is supplied by the release environment, never committed to Git.
val vkClientParameter = providers.environmentVariable("UNISON_VK_TEST_CLIENT_SECRET").orElse("")
val vkConfigDirectory = layout.buildDirectory.dir("generated/vk-config")
val generateVkConfig by tasks.registering {
    inputs.property("vkClientParameter", vkClientParameter)
    outputs.dir(vkConfigDirectory)
    doLast {
        val value = vkClientParameter.get()
        require(value.matches(Regex("[A-Za-z0-9]*")))
        vkConfigDirectory.get().file("unison-vk-client.txt").asFile.apply {
            parentFile.mkdirs()
            writeText(value, Charsets.UTF_8)
        }
    }
}
tasks.processResources {
    dependsOn(generateVkConfig)
    from(vkConfigDirectory)
}

tasks.matching { it.name in setOf("packageMsi", "packageExe", "packageDmg") }.configureEach {
    doFirst {
        check(vkClientParameter.get().isNotBlank() || project.findProperty("allowMissingVkClient") == "true") {
            "Для релиза не настроен параметр клиента ВК; для локальной проверки без входа используйте -PallowMissingVkClient=true"
        }
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.4")

    // Воспроизведение через libVLC (mp3 / m4a / webm / opus), медиаклавиши — через WinAPI (JNA)
    implementation("uk.co.caprica:vlcj:4.12.1")
    implementation("net.java.dev.jna:jna-platform:5.17.0")

    testImplementation(kotlin("test"))
    testImplementation(compose.desktop.uiTestJUnit4)
}

/*
 * VLC едет вместе с установщиком: libvlc + только аудио-плагины из установленного VLC.
 * Путь можно переопределить: ./gradlew -PvlcDir=D:/VLC packageMsi
 */
val vlcDir = (findProperty("vlcDir") as String?) ?: "C:/Program Files/VideoLAN/VLC"
val vlcResources = layout.buildDirectory.dir("vlc-resources")
val prepareVlc by tasks.registering(Copy::class) {
    from(vlcDir) {
        // vlc-cache-gen строит кеш плагинов уже на компьютере пользователя (см. Vlc.ensurePluginCache)
        include("libvlc.dll", "libvlccore.dll", "vlc-cache-gen.exe")
        include(
            "plugins/access/**", "plugins/audio_filter/**", "plugins/audio_mixer/**", "plugins/audio_output/**",
            "plugins/codec/**", "plugins/demux/**", "plugins/packetizer/**", "plugins/stream_filter/**",
            "plugins/logger/**", "plugins/misc/**",
        )
        // Видео-, субтитро- и аппаратные декодеры плееру музыки не нужны
        exclude("plugins/codec/*d3d*", "plugins/codec/*dxva*", "plugins/codec/*subs*", "plugins/codec/*ttml*",
            "plugins/codec/*libass*", "plugins/codec/*x26*", "plugins/codec/*dav1d*", "plugins/codec/*aom*",
            "plugins/codec/*libmpeg2*", "plugins/codec/*qsv*", "plugins/codec/*schroedinger*", "plugins/codec/*theora*",
            "plugins/codec/*zvbi*", "plugins/codec/*telx*", "plugins/codec/*cc_*", "plugins/codec/*svg*")
    }
    into(vlcResources.map { it.dir("windows") })
}

/* В Mac DMG включаем libVLC и плагины, чтобы пользователю не приходилось ставить VLC отдельно. */
val macVlcDir = (findProperty("macVlcDir") as String?) ?: "/Applications/VLC.app/Contents/MacOS"
val prepareMacVlc by tasks.registering(Copy::class) {
    from("$macVlcDir/lib") { into("lib") }
    from("$macVlcDir/plugins") { into("plugins") }
    into(vlcResources.map { it.dir("macos") })
    doFirst {
        require(file("$macVlcDir/lib/libvlc.dylib").isFile && file("$macVlcDir/plugins").isDirectory) {
            "VLC для Mac не найден в $macVlcDir. Установите VLC 3.x для Apple Silicon перед сборкой DMG."
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.musichub.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx512m", "-Dunison.version=$appVersion")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg)
            packageName = "Unison"
            packageVersion = appVersion
            // Только ASCII: MSI собирается в кодовой странице 1252, кириллица ломает WiX (LGHT0311)
            description = "Unison - Yandex Music, YouTube and VK in one player"
            vendor = "Vexorter42"
            copyright = "GPL-3.0"
            licenseFile.set(rootProject.file("LICENSE"))
            if (System.getProperty("os.name").startsWith("Windows") || System.getProperty("os.name").startsWith("Mac"))
                appResourcesRootDir.set(vlcResources)
            modules("java.instrument", "java.management", "java.naming", "java.net.http", "java.scripting", "java.sql",
                "jdk.crypto.ec", "jdk.httpserver", "jdk.unsupported", "jdk.zipfs", "jdk.accessibility")

            windows {
                iconFile.set(project.file("icons/unison.ico"))
                menuGroup = "Unison"
                shortcut = true
                menu = true
                dirChooser = true
                perUserInstall = true
                // Постоянный код обновления: новая версия ставится поверх старой
                upgradeUuid = "6f3c2d0e-8a4b-4f1e-9a57-2b6c1d7e5a31"
            }
            macOS {
                bundleID = "com.vexorter42.unison"
                // jpackage/CFBundleVersion не принимает ведущий ноль, пока общий релиз остаётся 0.x.
                packageVersion = "1.${appVersion.substringAfter('.')}"
                iconFile.set(project.file("icons/unison.icns"))
            }
        }
    }
}

afterEvaluate {
    if (System.getProperty("os.name").startsWith("Windows")) {
        tasks.matching { it.name.startsWith("package") || it.name.startsWith("createDistributable") || it.name == "prepareAppResources" }
            .configureEach { dependsOn(prepareVlc) }
    } else if (System.getProperty("os.name").startsWith("Mac")) {
        tasks.matching { it.name.startsWith("package") || it.name.startsWith("createDistributable") || it.name == "prepareAppResources" }
            .configureEach { dependsOn(prepareMacVlc) }
    }
}

// Живая проверка без интерфейса: ./gradlew smokeCheck -Pquery="Кино Группа крови"
tasks.register<JavaExec>("crossfadeCheck") {
    group = "verification"
    dependsOn(prepareVlc, "testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.CrossfadeCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register<JavaExec>("waveRefillCheck") {
    group = "verification"
    dependsOn(prepareVlc, "testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.WaveRefillCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register<JavaExec>("waveBatchCheck") {
    group = "verification"
    dependsOn(prepareVlc, "testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.WaveRefillCheckKt")
    systemProperty("unison.wave.fast", "true")
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register<JavaExec>("crossfadeBassCheck") {
    group = "verification"
    dependsOn(prepareVlc, "testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.CrossfadeCheckKt")
    systemProperty("unison.check.bass", "true")
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register<JavaExec>("searchLiveCheck") {
    group = "verification"
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.SearchLiveCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8")
}

tasks.register<JavaExec>("smokeCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.SmokeCheckKt")
    args((findProperty("query") as String?) ?: "Кино Группа крови")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Окно входа: открывается Chrome/Edge, токен и cookie читаются, окно закрывается само
tasks.register<JavaExec>("loginCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.LoginCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Время запуска: VLC из той же папки, что в установщике (build/vlc-resources/windows)
tasks.register<JavaExec>("startupCheck") {
    group = "verification"
    dependsOn(prepareVlc)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.StartupCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
    systemProperty("compose.application.resources.dir", vlcResources.get().dir("windows").asFile.absolutePath)
}

// Проверяет, что установленный VLC доступен на Mac без Windows-ресурсов.
tasks.register<JavaExec>("macVlcCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.StartupCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Запуск именно из подготовленных Mac ресурсов: CI выполняет после удаления системного VLC.
tasks.register<JavaExec>("macBundledVlcCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.StartupCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
    systemProperty("compose.application.resources.dir", vlcResources.get().dir("macos").asFile.absolutePath)
}

// Скриншоты экранов без звука и без изменения настроек: build/shots
tasks.register<JavaExec>("shotsCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.ShotsCheckKt")
    args(listOfNotNull(layout.buildDirectory.dir("shots").get().asFile.absolutePath, findProperty("palette") as String?))
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Звук через приложение для сферы: играет, пауза, перемотка, уровень басов (тихо, на временной папке данных)
tasks.register<JavaExec>("bassCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.BassCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Резервная копия в формате телефона — на временной папке данных
tasks.register<JavaExec>("backupCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.BackupCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Перенос плейлистов: разбор ссылок и перенос в «Мои плейлисты» (в сервисах ничего не создаётся)
tasks.register<JavaExec>("transferCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.TransferCheckKt")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Обновление с настоящего GitHub Releases: ./gradlew updateCheck -PfakeVersion=0.1.0 (установка не запускается)
tasks.register<JavaExec>("updateCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.UpdateCheckKt")
    args((findProperty("fakeVersion") as String?) ?: "0.0.1")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}

// Проверка интерфейса без окна: поиск → клик по треку → играет, скриншоты в build/ui-check
tasks.register<JavaExec>("uiCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.musichub.UiCheckKt")
    // -PfakeVersion=0.1.0 — показать карточку «Доступна новая версия»
    (findProperty("fakeVersion") as String?)?.let { systemProperty("unison.version", it) }
    args(layout.buildDirectory.dir("ui-check").get().asFile.absolutePath, (findProperty("query") as String?) ?: "Кино Группа крови")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
}
