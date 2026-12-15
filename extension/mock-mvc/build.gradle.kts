plugins {
    id("kotlin-library-convention")
}

dependencies {
    fun provided(dependencyNotation: Any) {
        compileOnly(dependencyNotation)
        testCompileOnly(dependencyNotation)
        runtimeOnly(dependencyNotation)
    }

    provided(projects.htmlParser)
    provided(projects.assertions)
    provided(libs.spring.webmvc)
    provided(libs.spring.test)
    provided(libs.jakarta.servlet.api)
}
