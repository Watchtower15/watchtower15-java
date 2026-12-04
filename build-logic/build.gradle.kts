plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.errorprone.plugin)
    implementation(libs.spotless.plugin)
    implementation(libs.japicmp.plugin)
}
