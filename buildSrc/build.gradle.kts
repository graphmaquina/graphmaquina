plugins { `kotlin-dsl` }
repositories { mavenCentral() }

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.checkstyle)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test {
    useJUnitPlatform()
    // StringRulesTest runs the rules of the production profile, which lives outside this build.
    inputs.file("../config/checkstyle/main.xml").withPathSensitivity(PathSensitivity.NONE)
    // The link tests run the lychee on the PATH and are skipped without it, so its version is an input of the tests:
    // installing, upgrading or removing lychee runs them again instead of reusing an earlier result.
    inputs.property("lychee", provider {
        try {
            ProcessBuilder("lychee", "--version").start().inputStream.bufferedReader().readText().trim()
        } catch (absent: java.io.IOException) {
            "absent"
        }
    })
}
// Gradle 9 builds only this jar for the main build, so the tests of the build logic run as its finalizer.
tasks.jar { finalizedBy(tasks.test) }
