// Build-script blocks of the page TES-A-142 (https://lightine.youtrack.cloud/articles/TES-A-142).
// Kept as text for the samples check; never compiled or applied. Labels as on the page.

// region TES-A-142 block 1
dependencies {
    implementation(platform("io.lightine.tessera:tessera-bom:1.2.0"))
    implementation("io.lightine.tessera:tessera-mrz-camera")
}

kotlin {
    compilerOptions {
        optIn.add("io.lightine.tessera.types.ExperimentalTesseraCameraApi")
    }
}
// endregion
