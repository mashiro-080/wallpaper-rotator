@echo off
setlocal
set "ROOT=%~dp0"
set "JAVA_HOME=%ROOT%tools\jdk17\jdk17.0.21_0"
set "GRADLE_USER_HOME=%ROOT%tools\gradle-home"
set "ANDROID_HOME=%ROOT%tools\android-sdk"
set "ANDROID_SDK_ROOT=%ROOT%tools\android-sdk"
call "%ROOT%tools\gradle-8.9\bin\gradle.bat" %*
