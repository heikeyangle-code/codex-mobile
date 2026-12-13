pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://jitpack.io")
            content {
                includeGroup("com.github.termux.termux-app")
            }
        }
    }
}

rootProject.name = "codex-mobile"

// Pure Kotlin/JVM Codex App Server JSON-RPC v2 protocol, transports, reducer & contract tests.
// Zero Android SDK dependencies so protocol changes are verified fast on plain JDK.
include(":codex-protocol")

// First-class zero-restart bilingual i18n runtime (Follow System / English / 简体中文).
include(":core-i18n")

// Dual-system execution kernel: native Termux (app.cdx/files/tx 16B ELF relocation)
// + Ubuntu 24.04 4-engine container (PRoot / Proroot / TAWCROOT v8 / Chroot).
include(":core-runtime")

// Theme-free rich rendering kernel: dual-path zero-flash GFM Markdown, RowHeightCache,
// syntax highlighting, Diff/ANSI parsers, offline MathJax 4 & Mermaid 12 lazy WebView.
include(":core-render")

// Native PTY & 60fps Termux TerminalView kernel + Foreground Service keep-alive & Android 16 ProgressStyle.
include(":core-terminal")

// Codex for Android native Jetpack Compose application (applicationId = "app.cdx").
include(":app")

// Cold-start Macrobenchmark harness targeting :app.
include(":benchmark")
