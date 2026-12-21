@echo off
rem Updates Dominion to the newest version on the site it came from, keeping your settings: double-click this.
rem It's Dominion.bat -U, which does the work (finding Python, saying where to get it if it isn't here).
setlocal
rem Double-clicked, the window waits for Enter before it closes, so what the update did can be read.
echo %CMDCMDLINE% | "%SystemRoot%\System32\find.exe" /i "%~nx0" >nul && set DOMINION_PAUSE=1
rem On one line, and then out: the update may replace this file while it runs, as Dominion.bat says of itself.
call "%~dp0Dominion.bat" -U & exit /b
