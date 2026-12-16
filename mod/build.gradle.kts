plugins {
    java
    id("net.neoforged.moddev")
}

base {
    archivesName.set("FundamentalScience")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

neoForge {
    version = "21.1.251"

    runs {
        create("client") {
            client()
        }
        create("server") {
            server()
            programArgument("--nogui")
        }
        create("gameTestServer") {
            // ModDevGradle has client/data/server convenience methods, but a
            // game-test server is selected through the documented run type.
            // Restrict discovery to ChemMod's namespace so optional-mod tests
            // do not turn this project harness into an upstream Create test run.
            // It exits with the required failed-test count on its own.
            type = "gameTestServer"
            gameDirectory.set(
                layout.projectDirectory.dir(
                    providers.gradleProperty("chemmod.runDir").getOrElse("run")
                )
            )
            systemProperty("neoforge.enabledGameTestNamespaces", "chemmod")
            gameDirectory.set(layout.projectDirectory.dir(providers.gradleProperty("chemmod.runDir").orElse("run")))
        }
    }

    mods {
        create("chemmod") {
            sourceSet(sourceSets.main.get())
        }
    }
}

val createApi = "maven.modrinth:LNytGWDc:UjX6dr61" // Create 6.0.10 for Minecraft 1.21.1
val ponderApi = "net.createmod.ponder:ponder-neoforge:1.0.82+mc1.21.1"
val flywheelApi = "dev.engine-room.flywheel:flywheel-neoforge-api-1.21.1:1.0.6"
val createRuntimeEnabled = providers.gradleProperty("chemmod.createRuntime")
    .map(String::toBoolean)
    .orElse(true)

// ModDevGradle adds its repositories at project level, so this repository must
// also live here rather than only in settings.gradle.kts.
repositories {
    maven {
        name = "Create"
        url = uri("https://maven.createmod.net")
    }
    maven {
        name = "Modrinth"
        url = uri("https://api.modrinth.com/maven")
        content {
            includeGroup("maven.modrinth")
        }
        metadataSources {
            mavenPom()
            artifact()
        }
    }
}

dependencies {
    implementation(project(":core"))
    add("additionalRuntimeClasspath", project(":core"))

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")

    // The adapter compiles against Create but never embeds it. The property lets
    // the smoke suite prove ChemMod still starts when Create is absent.
    compileOnly(createApi)
    // Create's published binary bundles these at runtime, but its API types
    // appear in the kinetic block entity's supertypes and must be resolvable to javac.
    compileOnly(ponderApi)
    compileOnly(flywheelApi)
    if (createRuntimeEnabled.get()) {
        // runtimeOnly makes ModDevGradle expose Create to the NeoForge mod scanner
        // for the integration smoke run; jarJar still leaves it out of ChemMod's JAR.
        runtimeOnly(createApi)
    }

    jarJar(project(":core"))
    jarJar("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")
    jarJar("org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.7.3")
    jarJar("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.7.3")
    add("additionalRuntimeClasspath", "org.jetbrains.kotlin:kotlin-stdlib:2.0.21")
    add("additionalRuntimeClasspath", "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.7.3")
    add("additionalRuntimeClasspath", "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.7.3")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    val properties = mapOf("modVersion" to project.version.toString())
    inputs.properties(properties)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(properties)
    }

    from(rootProject.file("LICENSE")) {
        into("META-INF")
        rename("LICENSE", "LICENSE_chemmod")
    }
    from(rootProject.file("THIRD_PARTY_NOTICES.md")) {
        into("META-INF")
    }
}
