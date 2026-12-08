@echo off
REM Build the IADS page-level FTS index from the approved local source manifest.
REM Usage: build_iads_index.bat "source-root" "manifest.json" ["output.db"] ["coverage.json"]

setlocal
cd /d "%~dp0"
if "%~2"=="" (
    echo Usage: %~nx0 "source-root" "manifest.json" ["output.db"] ["coverage.json"]
    exit /b 2
)
set "OUTPUT_DB=%~3"
if "%OUTPUT_DB%"=="" set "OUTPUT_DB=app/build/audit-iads-correction/blackhawk_iads_fts.db"
set "COVERAGE_REPORT=%~4"
if "%COVERAGE_REPORT%"=="" set "COVERAGE_REPORT=app/build/audit-iads-correction/iads-page-coverage.json"

python tools\generate_iads_index.py ^
  --source-root "%~1" ^
  --manifest "%~2" ^
  --output "%OUTPUT_DB%" ^
  --coverage-report "%COVERAGE_REPORT%"
if errorlevel 1 exit /b 1

echo [OK] IADS page index: %OUTPUT_DB%
