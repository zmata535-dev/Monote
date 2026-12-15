@echo off
setlocal
cd /d "%~dp0"
py -3 -m venv .venv
if errorlevel 1 goto :failed
call .venv\Scripts\activate.bat
python -m pip install -r requirements-build.txt
if errorlevel 1 goto :failed
python -m PyInstaller --noconfirm --clean --onefile --name Monote --icon monote.ico monote_client.py
if errorlevel 1 goto :failed
echo Built dist\Monote.exe
exit /b 0
:failed
echo Build failed. Install Python 3 and retry from Command Prompt.
exit /b 1
