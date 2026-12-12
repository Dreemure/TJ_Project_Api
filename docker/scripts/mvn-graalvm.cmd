@echo off
rem Run Maven inside the GraalVM JDK 25 container (host JDK stays unchanged).
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0mvn-graalvm.ps1" %*
