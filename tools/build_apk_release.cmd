@echo off
setlocal EnableExtensions

title Android APK Builder (release)

REM Same as your build_apk.cmd, but it builds the small RELEASE apk, signed with your own key.
REM Put keystore.properties and the .jks file in the project folder first (see docs\OWNER-GUIDE-fa.md).

set "TOOLS=D:\Android Tools"
set "JDK=%TOOLS%\jdk"
set "GRADLE=%TOOLS%\gradle"
set "SDK=%TOOLS%\sdk"

set "JAVA_HOME=%JDK%"
set "PATH=%JDK%\bin;%PATH%"
set "ANDROID_SDK_ROOT=%SDK%"
set "ANDROID_HOME=%SDK%"
set "ANDROID_USER_HOME=%TOOLS%\android-home"
set "GRADLE_USER_HOME=%TOOLS%\gradle-home"

echo.
echo ========================================
echo     ANDROID APK BUILDER (RELEASE)
echo ========================================
echo.

if not exist "%JDK%\bin\java.exe" goto missing
if not exist "%GRADLE%\bin\gradle.bat" goto missing
if not exist "%SDK%\platforms\android-34\android.jar" goto missing
if not exist "%SDK%\build-tools\34.0.0\aapt2.exe" goto missing

if "%~1"=="" (
    set /p "PROJECT=Enter full Android project folder: "
) else (
    set "PROJECT=%~1"
)

if not exist "%PROJECT%\settings.gradle.kts" (
    echo ERROR: settings.gradle.kts not found.
    goto failed
)

if not exist "%PROJECT%\app\build.gradle.kts" (
    echo ERROR: app\build.gradle.kts not found.
    goto failed
)

if not exist "%PROJECT%\keystore.properties" (
    echo WARNING: keystore.properties not found.
    echo The apk will be signed with a temporary key and will NOT update the app from GitHub builds.
    echo.
)

for %%I in ("%PROJECT%") do set "PROJECT_NAME=%%~nxI"

set "SDK_FWD=%SDK:\=/%"
>"%PROJECT%\local.properties" echo sdk.dir=%SDK_FWD%

if not exist "%TOOLS%\output" mkdir "%TOOLS%\output"
if not exist "%GRADLE_USER_HOME%" mkdir "%GRADLE_USER_HOME%"
if not exist "%ANDROID_USER_HOME%" mkdir "%ANDROID_USER_HOME%"

echo.
echo Project: %PROJECT%
echo.
echo Building the release APK. Please wait...
echo.

call "%GRADLE%\bin\gradle.bat" -p "%PROJECT%" assembleRelease --no-daemon --console=plain

if errorlevel 1 goto failed

if not exist "%PROJECT%\app\build\outputs\apk\release\app-release.apk" (
    echo ERROR: APK output file not found.
    goto failed
)

copy /y "%PROJECT%\app\build\outputs\apk\release\app-release.apk" "%TOOLS%\output\%PROJECT_NAME%-release.apk" >nul

echo.
echo ========================================
echo BUILD SUCCESSFUL
echo ========================================
echo.
echo APK:
echo %TOOLS%\output\%PROJECT_NAME%-release.apk
echo.
pause
exit /b 0

:missing
echo ERROR: Android tools are incomplete.
echo Check JDK, Gradle and Android SDK folders.
goto failed

:failed
echo.
echo BUILD FAILED. Copy the error messages and send them.
echo.
pause
exit /b 1
