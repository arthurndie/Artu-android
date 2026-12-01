// :core — everything that does not need Android: the agent loop, the AI brain formats, routing, self-checks,
// instant commands (English + French), the token meter, lessons, plans, skill signatures, Office/GIF writers…
// Plain Kotlin/JVM with no Android imports, so it can be compiled and tested on any computer.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    testLogging {
        events("passed", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
