@echo off
setlocal
cd /d "%~dp0"
title CueFrame setup

echo Setting up CueFrame...
echo.

set "BASEPY="
if not defined BASEPY (
  py -3.11 -c "import sys" >nul 2>&1 && set "BASEPY=py -3.11"
)
if not defined BASEPY (
  python -c "import sys; raise SystemExit(0 if sys.version_info >= (3, 11) else 1)" >nul 2>&1 && set "BASEPY=python"
)
if not defined BASEPY (
  py -3.13 -c "import sys" >nul 2>&1 && set "BASEPY=py -3.13"
)
if not defined BASEPY (
  py -3 -c "import sys; raise SystemExit(0 if sys.version_info >= (3, 11) else 1)" >nul 2>&1 && set "BASEPY=py -3"
)
if not defined BASEPY (
  echo Python 3.11 or newer was not found.
  echo Install it from https://www.python.org/downloads/ and run setup.bat again.
  echo.
  pause
  exit /b 1
)
echo Using Python: %BASEPY%

if exist "%~dp0.venv\Scripts\python.exe" goto install
echo Creating a private Python environment in .venv ...
%BASEPY% -m venv .venv
if errorlevel 1 goto fail

:install
if not exist "%~dp0.venv\Scripts\python.exe" (
  echo Could not create the Python environment.
  goto fail
)

echo Installing Python packages...
".venv\Scripts\python.exe" -m pip install --disable-pip-version-check -r requirements.txt
if errorlevel 1 goto fail

where ffmpeg >nul 2>&1
if errorlevel 1 (
  echo.
  echo FFmpeg was not found on PATH.
  echo CueFrame needs it to inspect videos. From an administrator terminal run:
  echo     winget install Gyan.FFmpeg
  echo Then reopen this window.
)

echo.
echo Setup finished. Double-click CueFrame.bat to start CueFrame.
echo.
pause
exit /b 0

:fail
echo.
echo Setup failed. Check the messages above and try again.
pause
exit /b 1
