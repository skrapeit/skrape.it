plugins {
    id("kotlin-jvm-convention")
}

configurations.testImplementation {
    // MockK is unused here and would replace the published 1.x coroutines dependency.
    exclude(group = "io.mockk")
}

dependencies {
    // Exercise the 1.x API against the latest stable pre-2.0 release.
    implementation("it.skrape:skrapeit:1.2.2")
}
