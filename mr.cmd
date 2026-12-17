@echo off
setlocal
rem Runs the Manhwa Recommender command line. Build it first with: gradlew.bat :cli:installDist

rem Use JAVA_HOME if it points at a JDK; otherwise look for one in %USERPROFILE%\.jdks
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" goto run
set "JAVA_HOME="
for /d %%D in ("%USERPROFILE%\.jdks\jdk-21*") do set "JAVA_HOME=%%~fD"
if not defined JAVA_HOME (
  echo No JDK found. Install JDK 21 or set JAVA_HOME.
  exit /b 1
)

:run
if not exist "%~dp0cli\build\install\mr\bin\mr.bat" (
  echo The command line isn't built yet. Run: gradlew.bat :cli:installDist
  exit /b 1
)
call "%~dp0cli\build\install\mr\bin\mr.bat" %*
exit /b %ERRORLEVEL%
