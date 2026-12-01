@echo off
setlocal EnableExtensions DisableDelayedExpansion

set "DM_VERSION=0.4.1"
set "DM_URL=https://github.com/carloscurbani-prog/doc-manager/releases/download/v%DM_VERSION%/DocManager-Windows-x64.zip"
set "DM_SHA256=dcfaaf5b5556258f87db5c3c54615c1933b57484f76e036bb099b0dcdeea7ebc"
set "DM_OWN_WORK="
if not defined LOCALAPPDATA exit /b 1
for %%D in ("%LOCALAPPDATA%\DocManager") do set "DM_ROOT=%%~fD"
set "DM_DEST=%DM_ROOT%\%DM_VERSION%"
set "DM_EXE=%DM_DEST%\DocManager\DocManager.exe"

if exist "%DM_EXE%" goto abrir
if not exist "%DM_ROOT%\." mkdir "%DM_ROOT%"
if not exist "%DM_ROOT%\." goto falha

set "DM_WORK_NAME=preparando-cmd-%RANDOM%-%RANDOM%-%RANDOM%"
for %%D in ("%DM_ROOT%\%DM_WORK_NAME%") do set "DM_WORK=%%~fD"
for %%D in ("%DM_WORK%") do if /I not "%%~dpD"=="%DM_ROOT%\" goto falha
mkdir "%DM_WORK%" || goto falha
set "DM_OWN_WORK=1"
set "DM_ZIP=%DM_WORK%\DocManager-Windows-x64.zip"

echo Baixando Doc Manager %DM_VERSION%...
curl.exe --fail --location --output "%DM_ZIP%" "%DM_URL%" || goto falha
certutil.exe -hashfile "%DM_ZIP%" SHA256 | findstr.exe /I /X /C:"%DM_SHA256%" >nul
if errorlevel 1 goto falha

echo Extraindo o pacote...
tar.exe -xf "%DM_ZIP%" -C "%DM_WORK%" || goto falha
if not exist "%DM_WORK%\DocManager\DocManager.exe" goto falha
del "%DM_ZIP%"
if exist "%DM_ZIP%" goto falha
ren "%DM_WORK%" "%DM_VERSION%"
if not exist "%DM_EXE%" goto falha
call :limpar

:abrir
start "" /D "%DM_DEST%\DocManager" "%DM_EXE%"
exit /b %ERRORLEVEL%

:falha
echo Falha ao baixar, verificar ou extrair o Doc Manager. 1>&2
call :limpar
exit /b 1

:limpar
if not defined DM_OWN_WORK exit /b 0
if not exist "%DM_WORK%\." exit /b 0
for %%D in ("%DM_WORK%") do if /I "%%~dpD"=="%DM_ROOT%\" if /I "%%~nxD"=="%DM_WORK_NAME%" rmdir /S /Q "%%~fD"
exit /b 0
