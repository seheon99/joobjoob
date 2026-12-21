plugins {
	java
	id("org.springframework.boot") version "4.2.0"
	id("io.spring.dependency-management") version "1.1.7"
}

group = "kr.seheon"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(25)
	}
}

repositories {
	mavenCentral()
}

extra["springModulithVersion"] = "2.2.0"

val jooqVersion = "3.21.9"
val codegenPostgres = "postgres@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328"
val migrations = layout.projectDirectory.dir("src/main/resources/db/migration")
val generatedJooq = layout.projectDirectory.dir("src/generated/jooq")
val codegen = sourceSets.create("codegen")

sourceSets.main {
	java.srcDir(generatedJooq)
}

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	implementation("org.springframework.boot:spring-boot-starter-data-jpa")
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.springframework.boot:spring-boot-starter-jooq")
	implementation("org.jooq:jooq:$jooqVersion")
	implementation("org.springframework.boot:spring-boot-starter-security")
	implementation("org.springframework.security:spring-security-oauth2-jose")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	implementation("org.apache.httpcomponents.client5:httpclient5")
	implementation("org.eclipse.angus:angus-mail")
	implementation("org.jsoup:jsoup:1.21.2")
	implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:3.3.0")
	implementation("org.flywaydb:flyway-database-postgresql")
	implementation("org.springframework.modulith:spring-modulith-starter-core")
	implementation("org.springframework.modulith:spring-modulith-starter-jpa")
	runtimeOnly("org.postgresql:postgresql")
	add(codegen.implementationConfigurationName, "org.jooq:jooq-codegen:$jooqVersion")
	add(codegen.implementationConfigurationName, "org.flywaydb:flyway-database-postgresql")
	add(codegen.implementationConfigurationName, "org.testcontainers:testcontainers-postgresql")
	add(codegen.runtimeOnlyConfigurationName, "org.postgresql:postgresql")
	testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
	testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
	testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.springframework.modulith:spring-modulith-starter-test")
	testImplementation("org.testcontainers:testcontainers-junit-jupiter")
	testImplementation("org.testcontainers:testcontainers-postgresql")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

fun JavaExec.configureJooqGeneration(output: File) {
	group = "jOOQ"
	classpath = codegen.runtimeClasspath
	mainClass = "kr.seheon.joobjoob.codegen.GenerateSchema"
	javaLauncher = javaToolchains.launcherFor(java.toolchain)
	inputs.dir(migrations).withPathSensitivity(PathSensitivity.RELATIVE)
	inputs.property("postgresImage", codegenPostgres)
	args(codegenPostgres, migrations.asFile.absolutePath, output.absolutePath)
	doFirst {
		check(output.deleteRecursively()) { "Could not clean the jOOQ staging directory." }
	}
}

tasks.register<JavaExec>("generateJooq") {
	description = "Generate the tracked Java schema from Flyway migrations."
	val staging = temporaryDir.resolve("schema")
	configureJooqGeneration(staging)
	outputs.dir(generatedJooq)
	doLast {
		project.sync {
			from(staging)
			into(generatedJooq)
		}
	}
}

tasks.register<JavaExec>("verifyJooq") {
	description = "Regenerate the Java schema independently and check it against the tracked sources."
	val staging = temporaryDir.resolve("schema")
	configureJooqGeneration(staging)
	doLast {
		val tracked = generatedJooq.asFile
		val expected = staging.walkTopDown().filter(File::isFile).associateBy { it.relativeTo(staging).invariantSeparatorsPath }
		val actual = tracked.walkTopDown().filter(File::isFile).associateBy { it.relativeTo(tracked).invariantSeparatorsPath }
		val differences = (expected.keys + actual.keys).sorted().filter { path ->
			val regenerated = expected[path]
			val checkedIn = actual[path]
			regenerated == null || checkedIn == null || !regenerated.readBytes().contentEquals(checkedIn.readBytes())
		}
		if (differences.isNotEmpty()) {
			throw GradleException("Generated jOOQ sources differ. Run ./gradlew generateJooq and include the changes:\n" +
				differences.joinToString("\n"))
		}
	}
}

dependencyManagement {
	imports {
		mavenBom("org.springframework.modulith:spring-modulith-bom:${property("springModulithVersion")}")
	}
}

tasks.withType<Test> {
	useJUnitPlatform()
	// ./gradlew test --tests '*OpenApiContractTests' -Popenapi.update rewrites openapi.yaml from the controllers.
	val contract = layout.projectDirectory.file("openapi.yaml")
	val updateContract = providers.gradleProperty("openapi.update").isPresent
	systemProperty("joobjoob.openapi.contract", contract.asFile.path)
	systemProperty("openapi.update", updateContract)
	// The contract check must rerun when openapi.yaml changes, and an update run must never be skipped.
	inputs.file(contract).withPathSensitivity(PathSensitivity.NONE).optional()
	if (updateContract) {
		outputs.upToDateWhen { false }
		outputs.cacheIf { false }
	}
	systemProperty("joobjoob.identity.withdrawal-ledger.path",
			layout.buildDirectory.file("withdrawals.ledger").get().asFile.path)
}
