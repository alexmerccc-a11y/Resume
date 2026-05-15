@echo off
setlocal

powershell -ExecutionPolicy Bypass -File "%~dp0run-local.ps1"
exit /b %errorlevel%
