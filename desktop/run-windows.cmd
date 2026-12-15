@echo off
setlocal
cd /d "%~dp0"
if exist "dist\Monote.exe" (
  "dist\Monote.exe"
) else (
  py -3 monote_client.py
)
