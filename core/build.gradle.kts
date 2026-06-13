plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

dependencies {
    // Reading is the protocol layer's output type; the dashboard binds against it.
    api(project(":protocol"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    // api, not implementation: DeviceFleetStateStore exposes StateFlow on its public surface.
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

tasks.test {
    useJUnitPlatform()
}
