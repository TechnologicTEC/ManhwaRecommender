@echo off
rem Runs the Manhwa Recommender command line. Build it first with: gradlew.bat :cli:installDist
"%~dp0cli\build\install\mr\bin\mr.bat" %*
