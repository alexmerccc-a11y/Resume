@echo off
setlocal
powershell -ExecutionPolicy Bypass -File "%~dp0publish-gitlab.ps1" %*
endlocal
