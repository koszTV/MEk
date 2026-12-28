plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mek.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mek.app" // nigdy nie zmieniaj: aktualizacje przestałyby się instalować
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "0.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Skrypty z tej wersji są w każdym APK: na start bez internetu i jako powrót po nieudanej aktualizacji.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("skrypty"))

    buildTypes {
        release { isMinifyEnabled = false }
        // Ten sam kod dla emulatora, z osobnym identyfikatorem i jednorazowym kluczem.
        create("proba") {
            initWith(getByName("release"))
            applicationIdSuffix = ".proba"
            versionNameSuffix = "-proba"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    testBuildType = "proba"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // prawdziwy; w testach jednostkowych Android daje tylko atrapy
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
