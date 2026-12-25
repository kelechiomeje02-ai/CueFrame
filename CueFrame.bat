@echo off
setlocal
cd /d "%~dp0"
title CueFrame

set "PY=python"
if exist "%~dp0.venv\Scripts\python.exe" set "PY=%~dp0.venv\Scripts\python.exe"

%PY% -c "import flask, playwright" >nul 2>&1
if errorlevel 1 (
  echo.
  echo CueFrame is missing its Python packages.
  echo Run setup.bat once, then double-click CueFrame.bat again.
  echo.
  pause
  exit /b 1
)

where ffmpeg >nul 2>&1
if errorlevel 1 (
  echo.
  echo CueFrame needs FFmpeg and FFprobe on PATH to read videos.
  echo Install them from an administrator terminal with:
  echo     winget install Gyan.FFmpeg
  echo Then close this window and open CueFrame again.
  echo.
  pause
  exit /b 1
)
where ffprobe >nul 2>&1
if errorlevel 1 (
  echo.
  echo CueFrame found FFmpeg but not FFprobe. Reinstall FFmpeg with:
  echo     winget install Gyan.FFmpeg
  echo.
  pause
  exit /b 1
)

%PY% app.py %*
if errorlevel 1 (
  echo.
  echo CueFrame stopped with an error. The details above may help.
  echo A log is kept at %LOCALAPPDATA%\CueFrame\cueframe.log
  echo.
  pause
)
