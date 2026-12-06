plugins {
    id("net.fabricmc.fabric-loom") version "1.18.3"
    `maven-publish`
}

version = property("mod_version").toString()
group = property("maven_group").toString()

base {
    archivesName.set(property("archives_base_name").toString())
}

loom {
    accessWidenerPath.set(file("src/main/resources/mc_bridge.accesswidener"))
}

repositories {
    maven("https://maven.fabricmc.net/") {
        name = "Fabric"
    }
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_version")}")

    testImplementation("net.fabricmc:fabric-loader-junit:${property("loader_version")}")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

val mcVersion = project.property("minecraft_version").toString()
val loaderVersion = project.property("loader_version").toString()
val modVersionStr = project.version.toString()

tasks.processResources {
    inputs.property("version", modVersionStr)
    inputs.property("minecraft_version", mcVersion)
    inputs.property("loader_version", loaderVersion)

    filesMatching("fabric.mod.json") {
        expand(
            "version" to modVersionStr,
            "minecraft_version" to mcVersion,
            "loader_version" to loaderVersion
        )
    }
}

tasks.jar {
    manifest {
        attributes(
            "Premain-Class" to "io.github.mcbridge.agent.BridgePremain",
            "Agent-Class" to "io.github.mcbridge.agent.BridgePremain",
            "Can-Redefine-Classes" to "true",
            "Can-Retransform-Classes" to "true",
            "Implementation-Title" to "ErlikBridger",
            "Implementation-Vendor" to "Er1ikHan",
            "Implementation-Version" to modVersionStr
        )
    }
}

tasks.test {
    useJUnitPlatform()
    val testWorkDir = layout.buildDirectory.dir("test-workdir").get().asFile
    workingDir = testWorkDir
    doFirst {
        testWorkDir.mkdirs()
        val mainOut = sourceSets.main.get().output
        val testOut = sourceSets.test.get().output
        val groupEntries = buildList {
            mainOut.classesDirs.files.forEach { if (it.exists()) add(it.absolutePath) }
            mainOut.resourcesDir?.let { if (it.exists()) add(it.absolutePath) }
            testOut.classesDirs.files.forEach { if (it.exists()) add(it.absolutePath) }
            testOut.resourcesDir?.let { if (it.exists()) add(it.absolutePath) }
        }
        systemProperty("fabric.classPathGroups", groupEntries.joinToString(File.pathSeparator))
    }
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
    }
}
