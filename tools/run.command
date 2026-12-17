#!/bin/zsh
# Runs loy_ble.py via Terminal.app (for hosts whose own app lacks Bluetooth permission).
# Usage: open -a Terminal tools/run.command   (arguments are read from tools/run.args, default: scan)
cd "$(dirname "$0")/.."
ARGS=$(cat tools/run.args 2>/dev/null || echo scan)
echo ">>> loy_ble.py $ARGS"
.venv/bin/python -u tools/loy_ble.py ${=ARGS}
echo ">>> done (exit=$?). You can close this window."
