plugins {
    kotlin("jvm")
}

dependencies {
    // SECP160r1 ECDH is not in the default JCA providers; BouncyCastle supplies it.
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

// Real captured fixtures live at repo-root tests/fixtures (single source of truth, shared with
// the design docs). Expose them on the test classpath, e.g. /protocol/delta3plus/payload-0010.hex.
sourceSets.test {
    resources.srcDir(rootProject.file("tests/fixtures"))
}

tasks.test {
    useJUnitPlatform()
}
