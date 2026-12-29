import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

val generatedWebUiDir = layout.buildDirectory.dir("generated/webui")
val appResourcesRoot = layout.buildDirectory.dir("app-resources")

val copyWebUi = tasks.register<Copy>("copyWebUi") {
    from(rootProject.file("web"))
    into(generatedWebUiDir.map { it.dir("static") })
}

// The Rust code in the native folder, which fits subtitles to the speech in a movie.
val buildZsync = tasks.register<Exec>("buildZsync") {
    val source = rootProject.file("native")
    inputs.files(fileTree(source) { include("Cargo.*", "src/**") })
    outputs.file(File(source, "target/release/zsync.exe"))
    workingDir = source
    commandLine("cargo", "build", "--release", "--locked")
}

val stageBundledFfmpeg = tasks.register("stageBundledFfmpeg") {
    dependsOn(buildZsync)
    val outDir = appResourcesRoot.map { it.dir("windows") }
    outputs.dir(outDir)
    doLast {
        val dest = outDir.get().asFile.apply { mkdirs() }
        val candidates = listOfNotNull(
            System.getenv("LOCALFLIX_FFMPEG_DIR")?.let(::File),
            rootProject.file("python-server"),
            File("C:/ffmpeg"),
            File("C:/ffmpeg/bin"),
        ) + (System.getenv("PATH")?.split(File.pathSeparatorChar)?.map(::File) ?: emptyList())

        rootProject.file("native/target/release/zsync.exe").copyTo(File(dest, "zsync.exe"), overwrite = true)

        for (exe in listOf("ffmpeg.exe", "ffprobe.exe")) {
            // A real ffmpeg is over 20 MB. Anything small is a package-manager shim (Chocolatey, Scoop) that only points
            // somewhere else and does not work once copied, so it is skipped.
            val found = candidates.map { File(it, exe) }.firstOrNull { it.isFile && it.length() > 20_000_000L }
            if (found != null) {
                found.copyTo(File(dest, exe), overwrite = true)
            }
        }
    }
}

// The text shown on the installer's license page: a short plain notice first, then the full GPL.
val appVersion = project.property("localflixVersion") as String
val installerLicense = tasks.register("prepareInstallerLicense") {
    inputs.property("version", appVersion)
    val gpl = rootProject.file("LICENSE")
    val out = layout.buildDirectory.file("installer/LICENSE.txt")
    inputs.file(gpl)
    outputs.file(out)
    doLast {
        val notice = """
            LocalFlix $appVersion
            Copyright 2026 Huerte. Free software under the GNU General Public License v3.
            Source code: https://github.com/Huerte/LocalFlix

            LocalFlix plays movie files you already own, on your own home network.
            It does not download or share movies, and it is only reachable from your own Wi-Fi.

            Included with LocalFlix:
              - FFmpeg (https://ffmpeg.org), used to convert movies your TV cannot play. FFmpeg is licensed under the GPL / LGPL.
              - Java runtime (OpenJDK), GPL v2 with the Classpath Exception.
              - NanoHTTPD (BSD), JmDNS (Apache 2.0), JNA (Apache 2.0) and JetBrains Compose (Apache 2.0).
              - Subtitle auto-sync from ZPlayer (GPL-3.0) with earshot speech detection (MIT or Apache 2.0).
              - Subtitles from OpenSubtitles.com and SubSource.net.
              - Poster data from IMDb and TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB.

            The full license text follows.
            ==========================================================================

        """.trimIndent()
        val f = out.get().asFile
        f.parentFile.mkdirs()
        f.writeText(notice + "\n\n" + gpl.readText(), Charsets.UTF_8)
    }
}

tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>().configureEach {
    dependsOn(installerLicense)
}

sourceSets {
    main {
        resources.srcDir(generatedWebUiDir)
    }
}

tasks.named("processResources") {
    dependsOn(copyWebUi)
}

tasks.matching { it.name.startsWith("prepareAppResources") }.configureEach {
    dependsOn(stageBundledFfmpeg)
}

dependencies {
    implementation(project(":core"))
    implementation(compose.desktop.currentOs)
    implementation("org.json:json:20231013")
    implementation("org.jmdns:jmdns:3.5.9")
    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")

    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.sarge.localflix.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "LocalFlix"
            packageVersion = property("localflixVersion") as String
            description = "Stream your local movies to your TV and home devices"
            vendor = "Huerte"
            copyright = "Copyright 2026 Huerte"
            appResourcesRootDir.set(appResourcesRoot)
            licenseFile.set(layout.buildDirectory.file("installer/LICENSE.txt"))

            modules("java.instrument", "java.management", "java.naming", "java.prefs", "java.sql", "jdk.unsupported")

            windows {
                menuGroup = "LocalFlix"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "8d3e4f9a-7b12-45c1-9c2a-3f8b71e09451"
                val icoFile = project.file("src/main/resources/icon.ico")
                if (icoFile.isFile) {
                    iconFile.set(icoFile)
                }
            }
        }
    }
}


// Draws every screen with made-up data into apps/windows/build/previews/*.png (no window, no server).
tasks.register<JavaExec>("renderPreviews") {
    group = "verification"
    description = "Renders each screen of the Windows app to a PNG for checking the UI by eye."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.sarge.localflix.desktop.PreviewRenderKt")
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}
