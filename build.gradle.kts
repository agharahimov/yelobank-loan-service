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

    group = "az.yelobank"
    version = "0.0.1-SNAPSHOT"

    java {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    tasks.named("bootJar") {
        enabled = false
    }

    if (path == ":services") {
        tasks.named("bootJar") {
            enabled = false
        }
    }
}
