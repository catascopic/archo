@echo off
rem Updates Dominion to the newest version on the site it came from, keeping your settings: double-click this.
rem It's Dominion.bat -U, which does the work (finding Python, saying where to get it if it isn't here).
setlocal
rem Double-clicked, the window waits for Enter before it closes, so what the update did can be read.
echo %CMDCMDLINE% | "%SystemRoot%\System32\find.exe" /i "%~nx0" >nul && set DOMINION_PAUSE=1
rem (goto) ends this file, and the rest of the line still runs: the update may replace it, as Dominion.bat says of itself.
(goto) 2>nul & set "DOMINION_PAUSE=%DOMINION_PAUSE%" & call "%~dp0Dominion.bat" -U
