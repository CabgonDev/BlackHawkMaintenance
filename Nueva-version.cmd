@echo off
setlocal
set "GUI=%~dp0scripts\nueva-version-gui.py"
where pythonw.exe >nul 2>&1
if %ERRORLEVEL%==0 (
    pythonw.exe "%GUI%" %*
    set "result=%ERRORLEVEL%"
) else (
    powershell.exe -NoProfile -File "%~dp0scripts\nueva-version.ps1" %*
    set "result=%ERRORLEVEL%"
    echo.
    pause
)
exit /b %result%
