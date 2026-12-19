@echo off
rem Plays Dominion: double-click this, or run it with options (Dominion.bat --help, Dominion.bat 192.168.1.20).
rem It runs the client in this folder, so its settings (dominion.toml) and the way back to a game are kept here.
setlocal
cd /d "%~dp0"
rem UTF-8, for the emoji and the cards' symbols.
chcp 65001 >nul

rem The Python launcher (py) if it's there, as it is with Python from python.org; else python.
set PYTHON=
where py >nul 2>nul && set PYTHON=py -3
if not defined PYTHON where python >nul 2>nul && set PYTHON=python
if not defined PYTHON goto :no_python
%PYTHON% -c "import sys; sys.exit(sys.version_info < (3, 12))" >nul 2>nul || goto :no_python

%PYTHON% -m dominion_client %*
set STATUS=%ERRORLEVEL%
goto :end

:no_python
echo Dominion needs Python 3.12 or later, and it isn't here.
echo Get it from https://www.python.org/downloads/ (tick "Add python.exe to PATH"), then run this again.
set STATUS=1

:end
rem Double-clicked, the window would close at once: wait, so the last lines can be read.
echo %CMDCMDLINE% | "%SystemRoot%\System32\find.exe" /i "%~nx0" >nul && pause
exit /b %STATUS%
