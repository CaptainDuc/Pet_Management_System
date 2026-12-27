@echo off
setlocal
pushd "%~dp0" || exit /b 1
title PetCare - Demo va SePay
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\open-petcare.ps1"
if errorlevel 1 pause
popd
