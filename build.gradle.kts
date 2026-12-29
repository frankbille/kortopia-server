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

// The tests that hold the API and the database still. They have no classes of the server on their classpath, so they can't use any:
// they get the finished program, start it, and talk to it over HTTP and SQL. Keep it so.
val contractTest: SourceSet = sourceSets.create("contractTest")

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

    "contractTestImplementation"(platform(libs.spring.boot.bom)) // only for the versions
    "contractTestImplementation"("org.junit.jupiter:junit-jupiter")
    "contractTestImplementation"("org.assertj:assertj-core")
    "contractTestImplementation"("org.testcontainers:testcontainers-postgresql")
    "contractTestImplementation"("org.postgresql:postgresql")
    "contractTestImplementation"("tools.jackson.core:jackson-databind")
    "contractTestImplementation"("org.yaml:snakeyaml")
    "contractTestRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    "contractTestRuntimeOnly"("org.slf4j:slf4j-nop")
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

/** What the contract tests start: the program that was just built, or the one in a published image (`-PcontractImage=`). */
abstract class ContractServer : CommandLineArgumentProvider {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val program: RegularFileProperty

    @get:Input
    @get:Optional
    abstract val image: Property<String>

    override fun asArguments() = listOfNotNull(
        "-Dcontract.program=${program.get().asFile}",
        image.orNull?.let { "-Dcontract.image=$it" },
    )
}

fun Test.contractTests() {
    group = "verification"
    testClassesDirs = contractTest.output.classesDirs
    classpath = contractTest.runtimeClasspath
    jvmArgumentProviders.add(
        objects.newInstance<ContractServer>().apply {
            program = tasks.bootJar.flatMap { it.archiveFile }
            image = providers.gradleProperty("contractImage")
        },
    )
    inputs.file("api/openapi.yaml").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("README.md").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("docker-compose.yml").withPathSensitivity(PathSensitivity.RELATIVE)
}

tasks.register<Test>(contractTest.name) {
    description = "Checks that the API and the database are what they were. Needs Docker."
    contractTests()
    inputs.dir("src/contractTest").withPathSensitivity(PathSensitivity.RELATIVE)
}

tasks.register<Test>("writeKeptAnswers") {
    description = "Writes what the contract tests compare with again. That is a change to the contract: see CLAUDE.md."
    contractTests()
    systemProperty("contract.write", "true")
    outputs.upToDateWhen { false }
}

tasks.check { dependsOn(testPostgres, contractTest.name) }
