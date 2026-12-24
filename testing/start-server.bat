@echo off
title NeoEssentials test SERVER
cd /d "%~dp0.."
call "%~dp0..\gradlew.bat" runServer
echo.
echo The server has stopped. Close this window, or run start-server.bat again.
pause
