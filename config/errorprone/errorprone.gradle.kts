// Refuses, in main and test sources alike, a comparison that can never be true: contains, get, remove, equals and the
// like take any Object, so when a String becomes a type of its own, a caller that still passes the String compiles and
// never finds anything. Error Prone runs inside javac with only the checks for that on. Shared by the root build's
// convention plugin and the included plugin build, like the Checkstyle script; applied to a project that already has
// the java plugin. A script and not Error Prone's Gradle plugin, so no third-party code runs while a build that may
// hold the signing key is configured; like Lombok, it is on the processor path alone and never reaches a consumer.
val errorprone = the<VersionCatalogsExtension>().named("libs").findLibrary("errorprone").get()
the<SourceSetContainer>().configureEach { dependencies.add(annotationProcessorConfigurationName, errorprone) }
tasks.withType<JavaCompile>().configureEach {
    // Error Prone reads javac's internals, which only a process started with these options opens to it.
    options.isFork = true
    options.forkOptions.jvmArgs = listOf("api", "file", "main", "model", "parser", "processing", "tree", "util")
        .map { "--add-exports=jdk.compiler/com.sun.tools.javac.$it=ALL-UNNAMED" } +
        listOf("code", "comp").map { "--add-opens=jdk.compiler/com.sun.tools.javac.$it=ALL-UNNAMED" }
    // The three options before the plugin's are the ones Error Prone requires of javac 21.
    options.compilerArgs.addAll(listOf("-XDcompilePolicy=simple", "--should-stop=ifError=FLOW",
        "-XDaddTypeAnnotationsToSymbol=true",
        "-Xplugin:ErrorProne -XepDisableAllChecks -Xep:CollectionIncompatibleType:ERROR " +
            "-Xep:EqualsIncompatibleType:ERROR"))
}
