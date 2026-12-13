@echo off
rem Starts the phone server. Needs Java 21 (adoptium.net).
set /p CODE=Type your secret code, then press Enter: 
java "%~dp0PhoneServer.java" 25580 "%CODE%"
pause
