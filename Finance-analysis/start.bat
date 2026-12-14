@echo off
rem SpendWise - one-command start on Windows (double-click, or: start.bat [-Rebuild ^| -Test ^| -Docker ^| -Reset])
chcp 65001 >nul
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0start.ps1" %*
