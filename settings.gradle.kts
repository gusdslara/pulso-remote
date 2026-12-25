pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "wear-remote-phone"
include(":core", ":phone", ":wear")
include(":gl-updater")
