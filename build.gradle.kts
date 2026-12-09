plugins {
    java
}

group = "dev.horizon"
version = (findProperty("ver") as String?) ?: "1.3.0"

repositories { mavenCentral() }

dependencies {
    compileOnly("net.portswigger.burp.extensions:montoya-api:2026.7")
    implementation("org.brotli:dec:0.1.2") // bundled into the single jar below
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile> {
    options.release = 21
    options.encoding = "UTF-8"
}

// Single drop-in jar: copy the runtime classpath (only org.brotli:dec) into it. No shadow plugin needed.
tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({ configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF")
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
    systemProperty("shot.sample.out", System.getProperty("shot.sample.out") ?: "")
    testLogging { events("passed", "failed"); showStandardStreams = true }
}
