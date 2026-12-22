@echo off
rem Plays Dominion: double-click this, or run it with options (Dominion.bat --help, Dominion.bat 192.168.1.20).
rem It runs the client in this folder, so its settings (settings.toml) and the way back to a game are kept here.
setlocal
rem UTF-8, for the emoji and the cards' symbols.
chcp 65001 >nul
rem Double-clicked, the window would close when the client stops: it waits for Enter first, so the last lines can be
rem read. (Update.bat, double-clicked, sets this itself before running this.)
echo %CMDCMDLINE% | "%SystemRoot%\System32\find.exe" /i "%~nx0" >nul && set DOMINION_PAUSE=1

rem The Python launcher (py) if it's there, as it is with Python from python.org; else python.
set PYTHON=
where py >nul 2>nul && set PYTHON=py -3
if not defined PYTHON where python >nul 2>nul && set PYTHON=python
if not defined PYTHON goto :no_python
%PYTHON% -c "import sys; sys.exit(sys.version_info < (3, 12))" >nul 2>nul || goto :no_python

rem (goto), with no label, ends this batch file there and then, and the rest of its line, already read, still runs. So
rem Ctrl+C in the client doesn't have cmd ask "Terminate batch job (Y/N)?" after, as there's none; and when -U replaces
rem this file while the client runs, nothing more of it is read. Ending it undoes setlocal, so DOMINION_PAUSE is set
rem again. The exit status is the client's.
(goto) 2>nul & set "DOMINION_PAUSE=%DOMINION_PAUSE%" & %PYTHON% "%~dp0dominion\__main__.py" %*

:no_python
echo Dominion needs Python 3.12 or later, and it isn't here.
echo Get it from https://www.python.org/downloads/ (tick "Add python.exe to PATH"), then run this again.
if defined DOMINION_PAUSE pause
exit /b 1
