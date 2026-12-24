@echo off
title NeoEssentials test CLIENT
cd /d "%~dp0.."
call "%~dp0..\gradlew.bat" runClientOwner
pause
