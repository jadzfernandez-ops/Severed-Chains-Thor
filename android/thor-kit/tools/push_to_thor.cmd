@echo off
rem Copies the HD content made by make_hd_content.py onto the Thor and unpacks it in the app's folder.
rem usage: push_to_thor.cmd "<output folder of make_hd_content.py>"
rem Needs: adb (Android platform-tools) on PATH, USB debugging on, Severed Chains started once and then CLOSED.
setlocal
set OUT=%~1
if "%OUT%"=="" (
  echo usage: push_to_thor.cmd "output folder"
  exit /b 1
)
set APP=/sdcard/Android/data/legend.severedchains.android/files

adb get-state >nul 2>&1 || (echo No device: connect the Thor with USB debugging on. & exit /b 1)
adb shell pidof legend.severedchains.android >nul 2>&1 && (echo Close Severed Chains on the Thor first. & exit /b 1)
adb shell ls %APP% >nul 2>&1 || (echo Start Severed Chains once on the Thor so it makes its folder, then close it. & exit /b 1)

for %%T in (dragoon4k hd-characters) do (
  if exist "%OUT%\%%T.tar" (
    echo Copying %%T.tar ...
    adb push "%OUT%\%%T.tar" /sdcard/Download/%%T.tar || exit /b 1
    echo Unpacking %%T ...
    adb shell "cd %APP% && tar -xf /sdcard/Download/%%T.tar && rm /sdcard/Download/%%T.tar" || exit /b 1
  )
)
echo Done. Start Severed Chains on the Thor.
