@echo off
setlocal

set "PROJECT_DIR=%~dp0"
set "ANDROID_HOME=%PROJECT_DIR%.android-sdk"
set "ANDROID_SDK_ROOT=%ANDROID_HOME%"
set "ANDROID_USER_HOME=%PROJECT_DIR%.android"
set "GRADLE_USER_HOME=%PROJECT_DIR%.gradle-home"

call "%PROJECT_DIR%gradlew.bat" assembleDebug
if errorlevel 1 exit /b %errorlevel%

echo.
echo APK ready: %PROJECT_DIR%app\build\outputs\apk\debug\app-debug.apk
endlocal
