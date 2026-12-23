import java.util.Properties

plugins { id("com.android.application") }
val releaseSigning = providers.environmentVariable("TRAMES_ANDROID_SIGNING_PROPERTIES").orNull?.let { path ->
    Properties().apply { file(path).inputStream().use { load(it) } }
}
// Keep the Rust archive path in Gradle's CMake configuration key.
val rustBuildDir = rootProject.file(providers.environmentVariable("CARGO_TARGET_DIR").getOrElse("target"))
android {
    namespace = "org.trames.android"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "org.trames.android"
        minSdk = 30
        targetSdk = 36
        versionCode = 7
        versionName = "0.2.5"
        testInstrumentationRunner = "org.trames.android.CpuAcceptance"
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake { arguments += listOf(
            "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
            "-DTRAMES_RUST_BUILD_DIR=${rustBuildDir.invariantSeparatorsPath}",
        ) } }
    }
    signingConfigs {
        if (releaseSigning != null) {
            create("localRelease") {
                storeFile = file(releaseSigning.getProperty("storeFile"))
                storeType = "PKCS12"
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
            if (releaseSigning != null) signingConfig = signingConfigs.getByName("localRelease")
        }
        create("validation") {
            initWith(getByName("release"))
            applicationIdSuffix = ".validation"
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { buildConfig = true }
    testBuildType = providers.gradleProperty("tramesTestBuildType").orElse("validation").get()
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
