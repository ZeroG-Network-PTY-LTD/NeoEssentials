@echo off
title NeoEssentials test BOTS
cd /d "%~dp0.."
python "%~dp0bots\bots.py" %*
pause
