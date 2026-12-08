plugins {
    java
    id("org.springframework.boot") version "3.2.5" apply false
    id("io.spring.dependency-management") version "1.1.6" apply false
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter:3.2.5")
}

allprojects {
    repositories {
        mavenCentral()
    }
}

subprojects {
    apply(plugin = "java")
    apply(plugin = "org.springframework.boot")
    apply(plugin = "io.spring.dependency-management")

    extra["netty.version"] = "4.1.141.Final"
    extra["testcontainers.version"] = "1.21.4"
    configure<io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension> {
        dependencies {
            dependency("org.springframework.security:spring-security-crypto:6.3.10")
            dependency("org.postgresql:postgresql:42.7.15")
        }
    }

    group = "az.yelobank"
    version = "0.0.1-SNAPSHOT"

    java {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Disable bootJar and bootRun for the services parent project
    if (project.name == "services") {
        tasks.named("bootJar") {
            enabled = false
        }
        tasks.named("bootRun") {
            enabled = false
        }
    } else {
        // Enable bootJar for actual service modules
        tasks.named("bootJar") {
            enabled = true
        }
        tasks.named("jar") {
            enabled = false
        }
    }
}
