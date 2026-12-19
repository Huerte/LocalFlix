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

val stageBundledFfmpeg = tasks.register("stageBundledFfmpeg") {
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

        for (exe in listOf("ffmpeg.exe", "ffprobe.exe")) {
            val found = candidates.map { File(it, exe) }.firstOrNull { it.isFile }
            if (found != null) {
                found.copyTo(File(dest, exe), overwrite = true)
            }
        }
    }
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
