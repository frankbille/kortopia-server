plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
}

group = "dk.frankbille.kortopia"
version = providers.gradleProperty("appVersion").getOrElse("dev")

kotlin {
    jvmToolchain(25)
    compilerOptions {
        allWarningsAsErrors = true
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

repositories { mavenCentral() }

dependencies {
    implementation(platform(libs.spring.boot.bom))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf") // the backoffice
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation(libs.bouncycastle) // Argon2
    implementation(libs.oidc)
    implementation(libs.imageio.webp) // reads WebP
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    runtimeOnly("org.xerial:sqlite-jdbc")

    testImplementation(platform(libs.spring.boot.bom))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("tools.jackson.dataformat:jackson-dataformat-yaml")
    testImplementation(libs.json.schema.validator)
}

springBoot { buildInfo { excludes = setOf("time") } } // without the time, the same code gives the same jar

tasks.jar { enabled = false }

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    maxHeapSize = "1g"
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

tasks.test { environment("KORTOPIA_TEST_DB", "sqlite") }

// The same tests on PostgreSQL, in a container that Testcontainers starts and removes.
val testPostgres by tasks.registering(Test::class) {
    group = "verification"
    description = "Runs all tests on PostgreSQL. Needs Docker."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    environment("KORTOPIA_TEST_DB", "postgres")
    shouldRunAfter(tasks.test)
}

tasks.check { dependsOn(testPostgres) }
