@echo off
rem Double click: puts the clean demo data back. See docs/DEPLOYMENT.md, "Reset the demo data".
python -I "%~dp0demo_data.py" restore
echo.
pause
