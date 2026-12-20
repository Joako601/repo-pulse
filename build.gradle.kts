import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    java
    alias(libs.plugins.spring.boot)
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

// Mockito must be attached as a Java agent: JDK 21+ warns about (and will eventually block)
// agents loaded dynamically at runtime.
val mockitoAgent = configurations.create("mockitoAgent")

dependencies {
    // Gradle-native BOM import instead of the io.spring.dependency-management plugin.
    val bootBom = platform(libs.spring.boot.bom)
    val modulithBom = platform(libs.spring.modulith.bom)
    implementation(bootBom)
    implementation(modulithBom)
    annotationProcessor(bootBom)
    mockitoAgent(bootBom)

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.restclient)
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.modulith.starter.core)
    implementation(libs.spring.modulith.starter.jpa)
    implementation(libs.flyway.postgresql)
    implementation(libs.springdoc.webmvc.ui)
    implementation(libs.spring.graphql)
    runtimeOnly(libs.postgresql)
    runtimeOnly(libs.micrometer.prometheus)
    runtimeOnly(libs.spring.modulith.actuator)
    annotationProcessor(libs.spring.boot.configuration.processor)

    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.boot.starter.data.jpa.test)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.spring.modulith.starter.test)
    testImplementation(libs.spring.modulith.docs)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.wiremock)
    testImplementation(libs.awaitility)
    testRuntimeOnly(libs.junit.platform.launcher)
    mockitoAgent(libs.mockito.core) { isTransitive = false }
}

tasks.processResources {
    // @projectName@ tokens (not ${...}) so Spring placeholders in YAML are left untouched.
    val tokens = mapOf("projectName" to project.name)
    inputs.properties(tokens)
    filesMatching("application*.yml") {
        filter<ReplaceTokens>("tokens" to tokens)
    }
}

tasks.jar {
    // Only the executable boot jar is needed; avoids two jars in build/libs.
    enabled = false
}

tasks.bootJar {
    archiveFileName = "app.jar"
}

// Module tests (@ApplicationModuleTest) start a context of their own each, so they run as a separate
// task, at the same time as the rest.
val moduleTest = tasks.register<Test>("moduleTest") {
    description = "Tests each application module in isolation."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/*ModuleTests.class")
}

tasks.test {
    exclude("**/*ModuleTests.class")
}

tasks.check {
    dependsOn(moduleTest)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // -Xshare:off: class data sharing is partially disabled anyway once an agent is attached.
    // TieredStopAtLevel=1: a test run is mostly startup, so heavy JIT optimization never pays off.
    jvmArgs("-javaagent:${mockitoAgent.asPath}", "-Xshare:off", "-XX:TieredStopAtLevel=1")
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Lets the Docker build cache all jars in a layer before copying the sources.
tasks.register("downloadDependencies") {
    description = "Resolves the jars needed to build the application."
    val jars = files(configurations.runtimeClasspath, configurations.compileClasspath, configurations.annotationProcessor)
    doLast { logger.lifecycle("Resolved ${jars.files.size} jars") }
}
