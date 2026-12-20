plugins {
    id("kotlin-jvm-convention")
}

dependencies {
    implementation(rootProject)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
