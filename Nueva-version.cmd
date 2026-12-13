@echo off
setlocal
powershell.exe -NoProfile -File "%~dp0scripts\nueva-version.ps1"
set "result=%ERRORLEVEL%"
echo.
pause
exit /b %result%
