plugins { kotlin("jvm") }
kotlin { jvmToolchain(21) }
dependencies {
    implementation("net.java.dev.jna:jna-platform:5.17.0")
}
