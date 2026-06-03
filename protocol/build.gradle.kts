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

tasks.test {
    useJUnitPlatform()
}
