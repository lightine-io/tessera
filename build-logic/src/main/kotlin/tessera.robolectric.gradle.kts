// A module whose Android host tests (testAndroidHostTest) run on Robolectric. Robolectric needs an
// Android runtime jar (android-all-instrumented) for the SDK a test runs on, and by default fetches
// it from Maven Central while the tests run. On CI that fetch failed the run on its own (HTTP 429
// from repo1.maven.org). Here Gradle resolves the jar as an ordinary dependency instead: it lands in
// Gradle's dependency cache (which the CI cache saves), is fetched with Gradle's retries, and
// Robolectric reads it from a local folder through `robolectric.dependency.dir`. With that property
// set, Robolectric never downloads; a jar that is missing from the folder fails the test
// (https://robolectric.org/configuring/ and
// https://robolectric.org/blog/2023/11/11/improving-android-all-downloading).
//
// Apply it next to `implementation(libs.robolectric)` in the module's androidHostTest dependencies.
// The runtime versions are pinned next to Robolectric's in gradle/libs.versions.toml; the two move
// together.
plugins {
    id("tessera.android-library")
}

val libs = the<VersionCatalogsExtension>().named("libs")

// One configuration per SDK a test runs on (the version catalog says which SDKs and why). The jars
// share one module name, so in a single configuration Gradle's conflict resolution would keep only
// the highest version.
val robolectricRuntimes =
    mapOf(
        "robolectricRuntimeApi34" to "robolectric-android-all-api34",
        "robolectricRuntimeApi23" to "robolectric-android-all-api23",
        "robolectricRuntimeApi37" to "robolectric-android-all-api37",
    ).map { (name, alias) ->
        val scope =
            configurations.dependencyScope(name) {
                description = "The Android runtime jar Robolectric runs this module's host tests against ($alias)."
            }
        dependencies.add(scope.name, libs.findLibrary(alias).get())
        configurations.resolvable("${name}Files") {
            extendsFrom(scope.get())
            // The jar alone: Robolectric loads it as is, and needs nothing its POM declares.
            isTransitive = false
        }
    }

// Keeps the Maven file name (android-all-instrumented-<version>.jar), the name Robolectric looks for.
val syncRobolectricRuntime =
    tasks.register<Sync>("syncRobolectricRuntime") {
        description = "Copies the Robolectric Android runtime jars into a local folder for the host tests."
        robolectricRuntimes.forEach { from(it) }
        into(layout.buildDirectory.dir("robolectric-runtime"))
    }

// The folder is a test input by content, not by absolute path, so the build cache entry stays
// reusable across checkouts.
class RobolectricDependencyDir(
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    val dir: Provider<Directory>,
) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> = listOf("-Drobolectric.dependency.dir=${dir.get().asFile.absolutePath}")
}

tasks.withType<Test>().matching { it.name == "testAndroidHostTest" }.configureEach {
    dependsOn(syncRobolectricRuntime)
    jvmArgumentProviders.add(RobolectricDependencyDir(layout.buildDirectory.dir("robolectric-runtime")))
    // Robolectric's runtime for API 36 and later sets a file descriptor through the JDK's internal
    // `jdk.internal.access` package (its ApplicationSharedMemory setup), which a JDK 17 or 21 test JVM
    // keeps closed: without this the first test at API 37 fails with "Failed to interact with raw
    // FileDescriptor internals".
    jvmArgs("--add-opens=java.base/jdk.internal.access=ALL-UNNAMED")
}
