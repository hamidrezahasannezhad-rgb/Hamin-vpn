```
Fetching distribution.
Downloading https://services.gradle.org/distributions/gradle-9.9.4-bin.zip
............10%.............20%.............30%.............40%.............50%.............60%.............70%.............80%............90%.............100%

Welcome to Gradle 9.9.4!

Here are the highlights of this release:
 - Performance improvements for Kotlin DSL compilation
 - Test filtering for non-method JUnit Platform tests
 - Wrapper settings preserved on upgrade
 - Predefined groups in the Problems API

For more details see https://docs.gradle.org/9.9.4/release-notes.html

To honour the JVM settings for this build a single-use Daemon process will be forked. For more on this, please refer to https://docs.gradle.org/9.9.4/userguide/gradle_daemon.html#sec:disabling_the_daemon in the Gradle documentation.
Daemon will be stopped at the end of the build 
> Task :app:preBuild UP-TO-DATE
> Task :app:prePlaystoreDebugBuild UP-TO-DATE
> Task :app:generatePlaystoreDebugBuildConfig
> Task :app:extractPlaystoreDebugSupportedLocales
> Task :app:mapPlaystoreDebugSourceSetPaths
> Task :app:generatePlaystoreDebugResources
> Task :app:generatePlaystoreDebugLocaleConfig
> Task :app:processPlaystoreDebugNavigationResources
> Task :app:packagePlaystoreDebugResources
> Task :app:javaPreCompilePlaystoreDebug
> Task :app:parsePlaystoreDebugLocalResources
> Task :app:checkPlaystoreDebugAarMetadata
> Task :app:compilePlaystoreDebugNavigationResources
> Task :app:generatePlaystoreDebugRFile
> Task :app:mergePlaystoreDebugResources
> Task :app:createPlaystoreDebugCompatibleScreenManifests
> Task :app:extractDeepLinksPlaystoreDebug
> Task :app:processPlaystoreDebugMainManifest
> Task :app:processPlaystoreDebugManifest
> Task :app:processPlaystoreDebugManifestForPackage
> Task :app:processPlaystoreDebugResources
> Task :app:prePlaystoreDebugUnitTestBuild UP-TO-DATE
> Task :app:javaPreCompilePlaystoreDebugUnitTest
> Task :app:preFdroidDebugBuild UP-TO-DATE
> Task :app:generateFdroidDebugBuildConfig
> Task :app:extractFdroidDebugSupportedLocales
> Task :app:mapFdroidDebugSourceSetPaths
> Task :app:generateFdroidDebugLocaleConfig
> Task :app:generateFdroidDebugResources
> Task :app:packageFdroidDebugResources
> Task :app:processFdroidDebugNavigationResources
> Task :app:parseFdroidDebugLocalResources
> Task :app:generateFdroidDebugRFile
> Task :app:compilePlaystoreDebugKotlin
> Task :app:compileFdroidDebugKotlin
e: file:///home/runner/work/Hamin-vpn/Hamin-vpn/V2rayNG/app/src/main/java/com/v2ray/ang/ui/tv/main/TvMainDrawer.kt:177:64 Unresolved reference 'ic_launcher_foreground'.

> Task :app:compilePlaystoreDebugKotlin
e: file:///home/runner/work/Hamin-vpn/Hamin-vpn/V2rayNG/app/src/main/java/com/v2ray/ang/ui/tv/main/TvMainDrawer.kt:177:64 Unresolved reference 'ic_launcher_foreground'.

> Task :app:compilePlaystoreDebugKotlin FAILED
> Task :app:compileFdroidDebugKotlin FAILED

[Incubating] Problems report is available at: file:///home/runner/work/Hamin-vpn/Hamin-vpn/V2rayNG/build/reports/problems/problems-report.html

FAILURE: Build completed with 2 failures.

1: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':app:compilePlaystoreDebugKotlin' (registered by plugin 'com.android.internal.application').
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.btapi.BuildToolsApiCompilationWork
   > Kotlin compiler: UNRESOLVED_REFERENCE
       Kotlin compiler error
         Unresolved reference 'ic_launcher_foreground'.
         Location: /home/runner/work/Hamin-vpn/Hamin-vpn/V2rayNG/app/src/main/java/com/v2ray/ang/ui/tv/main/TvMainDrawer.kt:177

* Try:
> Run with --stacktrace option to get the stack trace.
> Run with --info or --debug option to get more log output.
> Run with --scan to get full insights from a Build Scan (powered by Develocity).
> Get more help at https://help.gradle.org.
==============================================================================

2: Task failed with an exception.
-----------
* What went wrong:
Execution failed for task ':app:compileFdroidDebugKotlin' (registered by plugin 'com.android.internal.application').
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.btapi.BuildToolsApiCompilationWork
   > Kotlin compiler: UNRESOLVED_REFERENCE
       Kotlin compiler error
         Unresolved reference 'ic_launcher_foreground'.
         Location: /home/runner/work/Hamin-vpn/Hamin-vpn/V2rayNG/app/src/main/java/com/v2ray/ang/ui/tv/main/TvMainDrawer.kt:177

* Try:
> Run with --stacktrace option to get the stack trace.
> Run with --info or --debug option to get more log output.
> Run with --scan to get full insights from a Build Scan (powered by Develocity).
> Get more help at https://help.gradle.org.
==============================================================================

BUILD FAILED in 3m 10s
31 actionable tasks: 31 executed
GRADLE_EXIT=1
```

## Failed test files

## Failed test snippets
