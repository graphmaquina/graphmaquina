import org.pastalab.fray.gradle.tasks.FrayTestTask

plugins {
    id("graphmaquina.java-conventions")
    alias(libs.plugins.fray)
}

dependencies {
    testImplementation(project(":graphmaquina-core"))
    testImplementation(project(":graphmaquina-test"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.testkit)
    testRuntimeOnly(libs.junit.launcher)
}

// Off Fray's own JVM every Fray test is skipped, which would pass for a green run, so test only brings frayTest along.
// It cannot depend on it: Fray's plugin copies the dependencies of test to frayTest, which would then need itself.
tasks.test {
    enabled = false
    finalizedBy("frayTest")
}

tasks.withType<FrayTestTask>().configureEach {
    doNotTrackState("each run explores new schedules")
    maxParallelForks = 4
    // Its bugs are there to be found: DetectorTest runs them and requires each one to fail.
    exclude("**/SeededBugs.class")
}
