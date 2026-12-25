plugins {
    kotlin("jvm") version "2.3.10"
    kotlin("plugin.compose") version "2.3.10"
    kotlin("plugin.serialization") version "2.3.10"
    id("org.jetbrains.compose") version "1.10.3"
}

version = "0.8.0"

// The PC app is built from the TV app's own code for everything except screens and video, so a fix
// to channels, guide, films or recordings there reaches the PC too. The few Android classes that
// code touches are stood in for by src/main/kotlin/shim.
val shared = listOf(
    "data/ChannelRepository.kt", "data/DvrApi.kt", "data/GuideRepository.kt", "data/Models.kt",
    "data/NameCleaner.kt", "data/Net.kt", "data/Place.kt", "data/SettingsStore.kt", "data/VodMerge.kt",
    "data/VodModels.kt", "data/VodRepository.kt", "data/XtreamApi.kt",
    "ui/AppViewModel.kt", "update/ReleaseNotes.kt",
)
val sharedSrc = tasks.register<Sync>("sharedSources") {
    from("../app/src/main/java/uk/terry/terrytv") { include(shared) }
    into(layout.buildDirectory.dir("shared/uk/terry/terrytv"))
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(files(layout.buildDirectory.dir("shared")).builtBy(sharedSrc)) }
}
sourceSets.main { resources.srcDir("../app/src/main/res/font") }
// The TV app's own tests of that code, run against the stand-ins too.
kotlin.sourceSets.test { kotlin.srcDir("../app/src/test/java") }

// Everything but the operating system part, so the Windows package can be made on any computer.
val windowsOnly: Configuration by configurations.creating
val linuxOnly: Configuration by configurations.creating
val hostOnly = if (System.getProperty("os.name").startsWith("Windows")) windowsOnly else linuxOnly

dependencies {
    implementation(compose.desktop.common)
    implementation(compose.material3)
    windowsOnly(compose.desktop.windows_x64)
    linuxOnly(compose.desktop.linux_x64)
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel:2.9.6")
    implementation("androidx.datastore:datastore-preferences-core:1.1.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("net.sf.kxml:kxml2:2.3.0")
    implementation("net.java.dev.jna:jna:5.17.0")
    implementation("net.java.dev.jna:jna-platform:5.17.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

/** Runs TerryTV from the source on this computer. Needs libmpv: libmpv-2.dll on PATH, or libmpv.so. */
tasks.register<JavaExec>("run") {
    mainClass = "uk.terry.terrytv.pc.MainKt"
    classpath = sourceSets.main.get().runtimeClasspath + hostOnly
}

// Resolved as one set, so only one version of each library goes in.
val windowsRuntime: Configuration by configurations.creating {
    extendsFrom(configurations.implementation.get(), configurations.runtimeOnly.get(), windowsOnly)
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.attribute, org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType.jvm)
    }
}

/** All the jars for Windows, for tools/package-windows.sh. */
tasks.register<Sync>("windowsJars") {
    from(tasks.jar, windowsRuntime)
    into(layout.buildDirectory.dir("windows/app"))
}
