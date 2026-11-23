@echo off
REM =========================================================
REM Construye indices FTS para IADS y Sikorsky (BlackHawk)
REM =========================================================
cd /d "%~dp0"
echo [INFO] Iniciando generacion de indices para BlackHawk...
python build_fts_index.py
if %errorlevel% neq 0 (
    echo [ERROR] Fallo la generacion.
    exit /b 1
)
echo [OK] Bases de datos generadas correctamente.
