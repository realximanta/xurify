import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

ksp {
    arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.path)
}

val localSigning = Properties().also { properties ->
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use(properties::load)
}
fun signingValue(env: String, property: String): String? =
    providers.environmentVariable(env).orNull?.takeIf(String::isNotBlank)
        ?: localSigning.getProperty(property)?.takeIf(String::isNotBlank)

val releaseStore = signingValue("KEYSTORE_PATH", "storeFile")?.let(rootProject::file)
val releaseStorePassword = signingValue("KEYSTORE_PASSWORD", "storePassword")
val releaseAlias = signingValue("KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("KEY_PASSWORD", "keyPassword")

android {
    namespace = "com.xurify.music"
    compileSdk = libs.versions.compile.sdk.get().toInt()

    defaultConfig {
        applicationId = "com.xurify.music"
        minSdk = libs.versions.min.sdk.get().toInt()
        targetSdk = libs.versions.target.sdk.get().toInt()
        versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("VERSION_NAME").orNull ?: "0.2.0-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("ownerRelease") {
            storeFile = releaseStore
            storePassword = releaseStorePassword
            keyAlias = releaseAlias
            keyPassword = releaseKeyPassword
        }
    }
    buildTypes.getByName("release") {
        signingConfig = signingConfigs.getByName("ownerRelease")
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val requireReleaseSigning by tasks.registering {
    doLast {
        check(releaseStore?.isFile == true &&
            listOf(releaseStorePassword, releaseAlias, releaseKeyPassword).all { it != null }) {
            "Release signing is required. Configure the ignored keystore.properties or the signing environment."
        }
    }
}
tasks.matching { it.name == "packageRelease" || it.name == "packageReleaseBundle" }.configureEach {
    dependsOn(requireReleaseSigning)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.work)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    // Playback uses Guava Futures directly. Pin the patched Android flavor for every app variant.
    implementation(libs.guava)
    implementation(libs.media3.okhttp)
    implementation(libs.media3.database)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.androidx.room)
    ksp(libs.androidx.room.compiler)
    implementation(libs.google.auth)
    implementation(libs.coroutines.play)
    implementation(libs.kotlinx.coroutines)
    implementation(libs.okhttp)
    debugImplementation(libs.androidx.compose.tooling.preview)
    debugImplementation(libs.androidx.compose.tooling)
    debugImplementation(libs.androidx.compose.testmanifest)

    testImplementation(libs.junit)
    testImplementation(libs.json.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

/** Resolve the actual release runtime graph without signing or packaging an APK. */
tasks.register("exportReleaseDependencies") {
    val report = layout.buildDirectory.file("reports/security/release-dependencies.txt")
    outputs.file(report)
    doLast {
        val graph = configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult
        check(graph.allDependencies.none { it is UnresolvedDependencyResult }) { "Unresolved release dependency" }
        val modules = graph.allComponents.mapNotNull { it.id as? ModuleComponentIdentifier }
            .map { "${it.group}:${it.module}:${it.version}" }.distinct().sorted()
        check(modules.isNotEmpty())
        val guava = modules.filter { it.startsWith("com.google.guava:guava:") }
        check(guava == listOf("com.google.guava:guava:${libs.versions.guava.get()}")) {
            "Unexpected Guava release runtime resolution: $guava"
        }
        val output = report.get().asFile
        output.parentFile.mkdirs()
        output.writeText(modules.joinToString("\n", postfix = "\n"))
    }
}
