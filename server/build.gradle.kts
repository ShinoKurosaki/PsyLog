plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
}

group = "org.shinokurosaki.psylog"
version = "1.0.0"
application {
    mainClass = "org.shinokurosaki.psylog.ApplicationKt"
}

dependencies {
    api(project(":core:common"))
    implementation(libs.logback)
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)
    testImplementation(libs.ktor.serverTestHost)
    testImplementation(libs.kotlin.testJunit)
}
