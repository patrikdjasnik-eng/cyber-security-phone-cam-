import java.security.MessageDigest

plugins { id("com.android.application"); kotlin("android") }
android {
    namespace = "cz.rabbithollow.field"
    compileSdk = 35
    defaultConfig {
        applicationId = "cz.rabbithollow.field"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.4.0"
        ndk { abiFilters += providers.gradleProperty("targetAbi").orElse("arm64-v8a").get() }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    androidResources { noCompress += "tflite" }
    buildTypes {
        debug { applicationIdSuffix = ".preview";resValue("string","app_name","Field Preview") }
        release { isMinifyEnabled = false }
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}
dependencies {
    implementation(project(":core"))
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.32")
    implementation("com.google.ar:core:1.50.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
tasks.register("verifyVehicleModel") {
    val model = layout.projectDirectory.file("src/main/assets/efficientdet_lite0.tflite")
    inputs.file(model)
    doLast {
        check(model.asFile.exists()) { "Chybí model. Spusť python scripts/prepare_model.py" }
        val hash = MessageDigest.getInstance("SHA-256").digest(model.asFile.readBytes()).joinToString("") { "%02x".format(it) }
        check(hash == "0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb") { "Model má jiný kontrolní součet." }
    }
}
tasks.named("preBuild") { dependsOn("verifyVehicleModel") }
tasks.withType<Test>().configureEach {
    listOf("https.proxyHost","https.proxyPort","http.proxyHost","http.proxyPort","javax.net.ssl.trustStore").forEach {key->
        System.getProperty(key)?.let {systemProperty(key,it)}
    }
    systemProperty("robolectric.dependency.repo.url","https://repo.maven.apache.org/maven2")
}
