plugins {
id("com.android.application")
id("org.jetbrains.kotlin.android")
}

// 고정 서명 키: GitHub Secrets(KEYSTORE_BASE64 등)가 있으면 그 키로 서명해
// 덮어쓰기 업데이트가 가능하게 하고, 없으면 디버그 키로 폴백합니다.
// 버전은 0.01씩 올립니다 (1.00 -> 1.01 ...), versionCode도 함께 1씩 올립니다.
val ksFile = file(System.getenv("KEYSTORE_PATH") ?: "release.keystore")
val ksPassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
val ksAlias = System.getenv("KEY_ALIAS") ?: ""
val ksKeyPassword = System.getenv("KEY_PASSWORD") ?: ""
val hasKeystore = ksFile.exists()

android {
namespace = "com.dsa.test06"
compileSdk = 35

defaultConfig {
applicationId = "com.dsa.test06"
minSdk = 26
targetSdk = 35
versionCode = 138
versionName = "1.38"
ndk { abiFilters += "arm64-v8a" }
}

signingConfigs {
if (hasKeystore) {
create("release") {
storeFile = ksFile
storePassword = ksPassword
storeType = "PKCS12"
keyAlias = ksAlias
keyPassword = ksKeyPassword
}
}
}

buildTypes {
debug {
if (hasKeystore) {
signingConfig = signingConfigs.getByName("release")
}
}
release {
if (hasKeystore) {
signingConfig = signingConfigs.getByName("release")
}
}
}

buildFeatures {
viewBinding = true
}

compileOptions {
sourceCompatibility = JavaVersion.VERSION_17
targetCompatibility = JavaVersion.VERSION_17
}

kotlinOptions {
jvmTarget = "17"
}

testOptions {
// v1.38: org.json 등 안드로이드 스텁 클래스가 기본값을 반환하도록 (JVM 단위테스트용)
unitTests.isReturnDefaultValues = true
}

// 단위 테스트 JVM이 스레드/메모리를 과하게 잡지 않도록 제한 (저사양/제한 환경에서도 안정적으로 실행)
tasks.withType<Test>().configureEach {
maxHeapSize = "512m"
jvmArgs("-XX:+UseSerialGC", "-XX:ActiveProcessorCount=2", "-XX:CICompilerCount=2", "-Xss512k")
}
}

// v1.38: CI가 워크플로우 파일을 바꾸지 않아도 단위 테스트가 빌드와 함께 검증되도록
// assembleDebug 실행 시 testDebugUnitTest를 먼저 실행합니다. (test05와 동일한 방식)
tasks.configureEach {
if (name == "assembleDebug") {
dependsOn("testDebugUnitTest")
}
}

dependencies {
implementation("androidx.core:core-ktx:1.13.1")
implementation("androidx.appcompat:appcompat:1.7.0")
implementation("com.google.android.material:material:1.12.0")
implementation("androidx.recyclerview:recyclerview:1.3.2")
implementation("androidx.activity:activity-ktx:1.9.3")
implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
implementation("com.google.mlkit:text-recognition-korean:16.0.1")
implementation("androidx.work:work-runtime-ktx:2.9.0")
testImplementation("junit:junit:4.13.2")
testImplementation("org.json:json:20240303")
}
