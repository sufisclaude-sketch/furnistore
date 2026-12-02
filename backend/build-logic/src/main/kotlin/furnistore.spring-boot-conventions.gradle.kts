// Runnable Spring Boot applications (gateway and services).
// bootJar builds the executable jar; the plain jar (*-plain.jar) stays enabled because the
// integrationTest suite compiles against it.

plugins {
    id("furnistore.java-conventions")
    id("org.springframework.boot")
}

springBoot {
    buildInfo()
}
