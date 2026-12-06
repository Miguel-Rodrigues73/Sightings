import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Backend address. Emulator default: 10.0.2.2 is the host machine.
// Physical phone: add `sightings.baseUrl=http://<your-laptop-LAN-IP>:8080/` to local.properties.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val baseUrl: String = localProperties.getProperty("sightings.baseUrl") ?: "http://10.0.2.2:8080/"

android {
    namespace = "pt.sightings.core.data"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.location) // one-shot location (capture, nearby sort)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.core.ktx)

    api(libs.androidx.room.runtime) // api: SightingsDatabase (a RoomDatabase) is used by :app
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx) // background upload queue

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
