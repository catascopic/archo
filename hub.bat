@echo off
rem Hosts games for players who connect from elsewhere: builds the server if anything changed since
rem the last build, then runs `dominion hub` with the arguments given, as typed:
rem   hub.bat --port 1869 --save-dir C:\dominion-games --log-dir C:\dominion-logs
rem `hub.bat --help` lists the options. To update the server: git pull, stop the hub (Ctrl+C) and run
rem this again; the games it saved come back. It needs JDK 21, found by JAVA_HOME or on the path.
rem %~dp0 is this file's folder, ending in \ (so "%~dp0." for the folder itself, as a quoted
rem argument ending in \" would be misread), and %* every argument as typed.

call "%~dp0gradlew.bat" -q -p "%~dp0." installDist
if errorlevel 1 (
	echo The build failed, so the hub wasn't started.
	exit /b 1
)

rem The start script, which also switches the console to UTF-8. --show-address prints the address
rem players join at, which is this machine's public one (the router has to forward the port to it).
rem (goto), with no label, ends this file, and the rest of its line still runs: so Ctrl+C, which stops
rem the hub, isn't followed by "Terminate batch job (Y/N)?". The start script does the same (build.gradle.kts).
(goto) 2>nul & call "%~dp0build\install\dominion\bin\dominion.bat" hub --show-address %*
