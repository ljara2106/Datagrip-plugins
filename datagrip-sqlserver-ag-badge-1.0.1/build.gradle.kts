plugins {
    java
    kotlin("jvm") version "2.4.0"
    id("org.jetbrains.intellij.platform") version "2.19.0"
}

group = "com.example"
version = "1.0.1"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Build directly against a local DataGrip installation.
        // Override with: gradle buildPlugin -PdatagripHome=/path/to/DataGrip.app
        local(providers.gradleProperty("datagripHome").getOrElse("/Applications/DataGrip.app"))
        bundledPlugin("com.intellij.database")
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "262"
            untilBuild = "263.*"
        }
    }
}
