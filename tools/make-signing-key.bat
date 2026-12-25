@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0make-signing-key.ps1"
pause
