plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "vn.hudbridge"
    compileSdk = 35

    defaultConfig {
        applicationId = "vn.hudbridge"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "0.9.3"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Ký bằng khoá debug để cài thử được ngay; đổi sang khoá riêng khi phát hành.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // org.json có sẵn trên Android; test JVM cần bản thật.
    testImplementation("org.json:json:20240303")
}

tasks.withType<Test>().configureEach {
    System.getProperty("hlp.dump")?.let { systemProperty("hlp.dump", it) }
}
