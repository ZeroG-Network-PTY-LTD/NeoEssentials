@echo off
title NeoEssentials test MINEBOTS
rem Starts the Mineflayer bots (TestBuyer, TestFriend, TestSeller by default) against the test server.
rem Extra words are passed on, for example: start-minebots.bat Alice Bob --trade-after 30
cd /d "%~dp0minebots"
if not exist node_modules (
  echo Installing the bot packages once...
  call npm install
)
node bot.js %*
