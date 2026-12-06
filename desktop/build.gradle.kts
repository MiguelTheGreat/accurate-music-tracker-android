import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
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
    implementation(project(":shared:domain"))
    implementation(project(":shared:sync"))

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation(libs.kotlinx.coroutines.core)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.sqlite.jdbc)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

compose.desktop {
    application {
        mainClass = "com.musictracker.desktop.MainKt"
        jvmArgs(
            "-Xms32m",
            "-Xmx256m",
            "-XX:+UseG1GC",
            "-XX:MaxGCPauseMillis=10",
            "-XX:+CompactStrings",
            "-Dfile.encoding=UTF-8"
        )

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            modules(
                "java.base",
                "java.desktop",
                "java.sql",
                "java.naming",
                "java.logging",
                "java.management",
                "java.instrument",
                "jdk.unsupported",
                "jdk.crypto.ec"
            )
            packageName = "Collecto"
            packageVersion = (project.findProperty("desktopPackageVersion") as String?) ?: "1.0.5"
            description = "Collecto - Accurate Local-First Music Tracker for Windows"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("appResources"))

            windows {
                iconFile.set(project.file("src/main/resources/collecto-icon.ico"))
                menuGroup = "Collecto"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "9f4b2c7d-6a8e-4c1b-9e3f-5a2d8c7b4e10"
            }
        }
    }
}
