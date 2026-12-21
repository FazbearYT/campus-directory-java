plugins {
    application
    java
    id("org.openjfx.javafxplugin") version "0.1.0"
}

group = "ru.fazbear"
version = "v6.0.0"

repositories {
    mavenCentral()
}

javafx {
    version = "21.0.12"
    modules = listOf("javafx.controls")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web:3.5.16")
    implementation(platform("com.fasterxml.jackson:jackson-bom:2.21.8"))
    implementation("com.fasterxml.jackson.core:jackson-databind")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "ru.fazbear.campusdirectory.DirectoryClient"
}

val serverClass = "ru.fazbear.campusdirectory.DirectoryServer"

tasks.register<JavaExec>("runServer") {
    group = "application"
    mainClass = serverClass
    classpath = sourceSets.main.get().runtimeClasspath
}

val serverScripts = tasks.register<CreateStartScripts>("serverScripts") {
    applicationName = "directory-server"
    mainClass = serverClass
    outputDir = layout.buildDirectory.dir("serverScripts").get().asFile
    classpath = tasks.startScripts.get().classpath
}

distributions.main {
    contents {
        from(serverScripts) {
            into("bin")
            filePermissions { unix("755") }
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 21
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all", "-Werror"))
}

tasks.test {
    useJUnitPlatform()
}
