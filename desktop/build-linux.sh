#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements-build.txt
python -m PyInstaller --noconfirm --clean --onefile --name Monote monote_client.py
chmod +x dist/Monote
echo "Built dist/Monote"
