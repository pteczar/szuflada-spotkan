plugins {
    kotlin("jvm") version "2.3.20"
    `java-library`
    id("com.vanniktech.maven.publish") version "0.37.0"
}

group = "io.github.dinbtechit"
version = "0.1.0"

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain {} // use the running JDK
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

dependencies {
    // No runtime dependencies.
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

// Maven Central (Sonatype Central Portal). Credentials and the signing key come
// from environment variables in CI (see .github/workflows/release.yml):
// ORG_GRADLE_PROJECT_mavenCentralUsername/Password,
// ORG_GRADLE_PROJECT_signingInMemoryKey/KeyPassword.
mavenPublishing {
    publishToMavenCentral()
    // Sign when a key is provided (CI release); local builds stay unsigned.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates("io.github.dinbtechit", "spake2-boringssl", version.toString())
    pom {
        name.set("spake2-boringssl")
        description.set("SPAKE2 over Edwards25519 in pure Kotlin, wire-compatible with BoringSSL and Android ADB wireless pairing.")
        inceptionYear.set("2026")
        url.set("https://github.com/dinbtechit/spake2-boringssl")
        licenses {
            license {
                name.set("Apache-2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("dinbtechit")
                name.set("dinbtechit")
                url.set("https://github.com/dinbtechit")
            }
        }
        scm {
            url.set("https://github.com/dinbtechit/spake2-boringssl")
            connection.set("scm:git:https://github.com/dinbtechit/spake2-boringssl.git")
            developerConnection.set("scm:git:ssh://git@github.com/dinbtechit/spake2-boringssl.git")
        }
    }
}
