@echo off
setlocal
cd /d "%~dp0"
set "PY=python"
if exist "%~dp0.venv\Scripts\python.exe" set "PY=%~dp0.venv\Scripts\python.exe"
%PY% -m unittest discover -s tests -v
echo.
pause
