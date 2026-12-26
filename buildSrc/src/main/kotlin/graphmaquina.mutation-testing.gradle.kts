plugins { java }

// Mutation testing with PIT: it changes the module's compiled classes one instruction at a time and runs the unit tests
// that cover each change, so a change no test notices is behavior the tests do not check. It only reports: nothing
// depends on the task, and surviving mutants do not fail it. PIT's own command line runs in a process of its own, not
// through a Gradle plugin, so no third-party code runs while a build that may hold the signing key is configured.
val pitest: Configuration = configurations.create("pitest") { isCanBeConsumed = false }
val catalog = the<VersionCatalogsExtension>().named("libs")
dependencies {
    pitest(catalog.findLibrary("pitest").get())
    pitest(catalog.findLibrary("pitest-junit5").get())
}

// One analysis at a time: each takes most of the cores, and PIT counts a test that runs late as a detected mutant.
abstract class PitestTurn : BuildService<BuildServiceParameters.None>
val turn = gradle.sharedServices.registerIfAbsent("pitestTurn", PitestTurn::class) { maxParallelUsages = 1 }

tasks.register<JavaExec>("pitest") {
    group = "verification"
    description = "Reports the changes to this module's classes that its unit tests do not notice"
    usesService(turn)
    val test = tasks.test.get()
    val main = sourceSets.main.get()
    val suite = sourceSets.test.get().runtimeClasspath
    val report = layout.buildDirectory.dir("reports/pitest").get().asFile
    val targets = providers.gradleProperty("pitestClasses").orElse("io.github.graphmaquina.*")
    val classes = main.output.classesDirs
    val sources = main.java.sourceDirectories
    // The tests are the ones the module's test task runs, and run as it runs them: with its JVM arguments, which name
    // neither the heap nor the temporary directory Gradle gives a test worker.
    val tests = test.candidateClassFiles
    val temporary = temporaryDir.resolve("tests")
    val jvm = listOf("-Xmx512m", "-Djava.io.tmpdir=$temporary") + test.allJvmArgs
    inputs.files(suite)
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
    classpath = pitest
    mainClass = "org.pitest.mutationtest.commandline.MutationCoverageReport"
    argumentProviders.add(CommandLineArgumentProvider {
        val names = mutableListOf<String>()
        tests.visit { if (!isDirectory && '$' !in name) names += path.removeSuffix(".class").replace('/', '.') }
        listOf("--reportDir=$report", "--outputFormats=HTML,XML", "--verbosity=NO_SPINNER",
            "--features=+auto_threads", "--targetClasses=" + targets.get(), "--targetTests=" + names.joinToString(","),
            "--mutableCodePaths=" + classes.joinToString(","), "--sourceDirs=" + sources.joinToString(","),
            "--includeLaunchClasspath=false", "--classPath=" + suite.joinToString(","),
            "--argLine=" + jvm.joinToString(" "), "--inputEncoding=UTF-8", "--outputEncoding=UTF-8")
    })
    // PIT prints its help and exits with 0 when it cannot read an option, so only a new report proves that it ran.
    doFirst {
        report.deleteRecursively()
        temporary.deleteRecursively()
        temporary.mkdirs()
    }
    doLast {
        // PIT kills its workers, so what their tests delete as the JVM exits is left behind: 25 GB for the processor.
        temporary.deleteRecursively()
        check(report.resolve("mutations.xml").isFile) { "PIT analyzed nothing; its output above says why" }
    }
}
