pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "BrasilLauncher"
include(":jre_lwjgl3glfw")
include(":jre_lwjgl3glfw:lwjgl-3.3.3")
include(":jre_lwjgl3glfw:lwjgl-3.4.1")
include(":WorldManager")
include(":TextureViewer")
include(":SkinStudio")
include(":MeshViewer")
include(":RustEngine")
include(":RustEngineDemo")
include(":BrasilLauncher")
