import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.DataInputStream
import java.nio.file.Files

plugins {
    java
    application
    alias(libs.plugins.kotlin.jvm)
}

group = "ua.kpi.comsys"
version = "1.0.0"

repositories { mavenCentral() }

java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }
kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
        freeCompilerArgs.add("-Xjspecify-annotations=strict")
        allWarningsAsErrors.set(true)
    }
}
tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

dependencies {
    implementation(libs.jspecify)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.jdk8)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass.set("ua.kpi.comsys.java.HybridApp")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}

tasks.startScripts {
    doLast {
        Files.deleteIfExists(windowsScript.toPath())
    }
}

distributions {
    main {
        contents { exclude("**/*.bat") }
    }
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("passed", "skipped", "failed") }
}

// Check the complete Java/Kotlin output, including compiler-generated classes.
tasks.register("verifyBytecode") {
    group = "verification"
    description = "Verifies Java 25 bytecode (major version 69) for every main class."
    dependsOn(tasks.classes)
    doLast {
        val classes = sourceSets.main.get().output.classesDirs.asFileTree
            .matching { include("**/*.class") }.files.sortedBy { it.path }
        check(classes.isNotEmpty()) { "No compiled main classes found" }
        classes.forEach { file ->
            DataInputStream(file.inputStream().buffered()).use { input ->
                check(input.readInt() == 0xCAFEBABE.toInt()) { "Invalid class: $file" }
                input.readUnsignedShort()
                val major = input.readUnsignedShort()
                check(major == 69) { "${file.name}: expected major 69, got $major" }
                println("${file.relativeTo(layout.buildDirectory.get().asFile)}: major version: $major")
            }
        }
    }
}
tasks.check { dependsOn("verifyBytecode") }
