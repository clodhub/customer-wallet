// Compiles the component's Kotlin, its Android calls against the Android SDK's android.jar, with the checks of
// tests/android, then runs the checks on the JVM. tests/native.py copies this project to a temporary folder and passes
// every path as a property.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    application
}

repositories { mavenCentral() }

fun path(name: String) = file(findProperty(name) as String? ?: error("-P$name is missing"))

layout.buildDirectory.set(path("buildRoot"))

dependencies { compileOnly(files(path("androidJar"))) }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    sourceSets.main {
        kotlin.srcDir(path("sources"))
        kotlin.srcDir(path("checks"))
        kotlin.exclude("**/*.kts")
        (findProperty("exclude") as String?)?.split(",")?.filter { it.isNotBlank() }?.forEach { kotlin.exclude("**/$it") }
    }
}

application { mainClass.set("MainKt") }

tasks.named<JavaExec>("run") { workingDir = path("packageRoot") }
