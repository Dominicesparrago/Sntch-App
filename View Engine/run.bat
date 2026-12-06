@echo off
REM SNTCH View Engine Launcher — Windows Command Prompt
REM Usage: run.bat [--preview|--simulation|--hardware|--software|--integration|--debug|--stop|--help]

setlocal enabledelayedexpansion

set "VIEW_ENGINE_DIR=%~dp0"
set "PROJECT_ROOT=%VIEW_ENGINE_DIR%.."
set "FRONTEND_DIR=%VIEW_ENGINE_DIR%frontend"
set "BACKEND_DIR=%VIEW_ENGINE_DIR%backend"
set "LOGS_DIR=%VIEW_ENGINE_DIR%logs"
set "PORT=8080"
set "BACKEND_PORT=8081"
set "MODE=integration"
set "DEBUG=false"
set "STOP=false"

REM Parse arguments
:parse_args
if "%~1"=="" goto :args_done
if "%~1"=="--preview" set "MODE=preview" & shift & goto :parse_args
if "%~1"=="--simulation" set "MODE=simulation" & shift & goto :parse_args
if "%~1"=="--hardware" set "MODE=hardware" & shift & goto :parse_args
if "%~1"=="--software" set "MODE=software" & shift & goto :parse_args
if "%~1"=="--integration" set "MODE=integration" & shift & goto :parse_args
if "%~1"=="--debug" set "DEBUG=true" & shift & goto :parse_args
if "%~1"=="--stop" set "STOP=true" & shift & goto :parse_args
if "%~1"=="--help" goto :show_help
if "%~1"=="-h" goto :show_help
echo Unknown option: %~1
echo Use --help for usage information
exit /b 1

:show_help
echo SNTCH View Engine Launcher
echo.
echo Usage: run.bat [OPTIONS]
echo.
echo Options:
echo   --preview       Launch in preview mode (static HTML only)
echo   --simulation    Launch with simulation engine only
echo   --hardware      Launch hardware simulator focus
echo   --software      Launch software simulator focus
echo   --integration   Launch full integration mode (default)
echo   --debug         Enable debug logging
echo   --stop          Stop all running View Engine processes
echo   --help, -h      Show this help message
echo.
echo Examples:
echo   run.bat                    # Full integration mode
echo   run.bat --preview          # Static preview only
echo   run.bat --hardware --debug # Hardware sim with debug
echo   run.bat --stop             # Stop all processes
echo.
echo The View Engine will be available at http://localhost:%PORT%
exit /b 0

:args_done

REM Colors (using ANSI if supported)
for /f %%a in ('echo prompt $E ^| cmd') do set "ESC=%%a"
set "RED=%ESC%[91m"
set "GREEN=%ESC%[92m"
set "YELLOW=%ESC%[93m"
set "BLUE=%ESC%[94m"
set "CYAN=%ESC%[96m"
set "NC=%ESC%[0m"

echo %CYAN%
echo ╔══════════════════════════════════════════════════════════╗
echo ║           SNTCH View Engine Launcher                       ║
echo ║     Interactive System Preview & Simulation                ║
echo ╚══════════════════════════════════════════════════════════╝
echo %NC%

if "%STOP%"=="true" goto :stop_processes

REM Check dependencies
echo %BLUE%[INFO]%NC% Checking dependencies...

set "HAS_NODE=false"
set "HAS_PYTHON=false"

where node >nul 2>nul
if not errorlevel 1 (
    for /f "delims=" %%a in ('node --version') do set "NODE_VERSION=%%a"
    echo %GREEN%[OK]%NC% Node.js found: %NODE_VERSION%
    set "HAS_NODE=true"
) else (
    echo %YELLOW%[WARN]%NC% Node.js not found (backend features disabled)
)

where python >nul 2>nul
if not errorlevel 1 (
    for /f "delims=" %%a in ('python --version') do set "PY_VERSION=%%a"
    echo %GREEN%[OK]%NC% Python found: %PY_VERSION%
    set "HAS_PYTHON=true"
) else (
    echo %YELLOW%[WARN]%NC% Python not found (advanced simulation disabled)
)

echo %GREEN%[OK]%NC% Dependency check complete

:prepare_environment
echo %BLUE%[INFO]%NC% Preparing environment...

if not exist "%LOGS_DIR%" mkdir "%LOGS_DIR%"
if not exist "%FRONTEND_DIR%\applications\desktop-app" mkdir "%FRONTEND_DIR%\applications\desktop-app"
if not exist "%FRONTEND_DIR%\applications\mobile-app" mkdir "%FRONTEND_DIR%\applications\mobile-app"

REM Copy existing assets
if exist "%PROJECT_ROOT%\user-resources\prototypes\sntch-prototype.html" (
    copy /y "%PROJECT_ROOT%\user-resources\prototypes\sntch-prototype.html" "%FRONTEND_DIR%\applications\mobile-app\index.html" >nul
)

if exist "%PROJECT_ROOT%\hardware\panel-preview.html" (
    copy /y "%PROJECT_ROOT%\hardware\panel-preview.html" "%FRONTEND_DIR%\applications\hardware-sim.html" >nul
    copy /y "%PROJECT_ROOT%\hardware\panel-preview-driver.js" "%FRONTEND_DIR%\applications\" >nul
    copy /y "%PROJECT_ROOT%\hardware\config.json" "%FRONTEND_DIR%\applications\" >nul
    copy /y "%PROJECT_ROOT%\hardware\config.js" "%FRONTEND_DIR%\applications\" >nul
)

if exist "%PROJECT_ROOT%\hardware\SNTCH_Hardware_Faces_UI_Preview.html" (
    copy /y "%PROJECT_ROOT%\hardware\SNTCH_Hardware_Faces_UI_Preview.html" "%FRONTEND_DIR%\applications\hw-faces.html" >nul
)

REM Create desktop app entry
if not exist "%FRONTEND_DIR%\applications\desktop-app\index.html" (
    echo ^<!DOCTYPE html^> > "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo ^<html lang="en"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo ^<head^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^<meta charset="UTF-8"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^<meta name="viewport" content="width=device-width, initial-scale=1.0"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^<title^>SNTCH Desktop App^</title^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^<style^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     body { margin: 0; font-family: 'Roboto Condensed', sans-serif; background: #F2F8F4; height: 100vh; display: flex; flex-direction: column; } >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     .header { background: linear-gradient(135deg, #14532D 0%, #10281D 100%); color: white; padding: 20px; } >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     .content { flex: 1; padding: 20px; overflow: auto; } >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     .card { background: white; border: 1px solid #DCE9E0; border-radius: 14px; padding: 20px; margin-bottom: 16px; } >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     .btn { background: #14532D; color: white; border: none; padding: 12px 24px; border-radius: 14px; font-weight: 600; cursor: pointer; } >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     .btn:hover { background: #10281D; } >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^</style^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo ^</head^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo ^<body^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^<div class="header"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^<h1^>SNTCH Desktop Application^</h1^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^<p^>Teacher Dashboard - Classroom Management^</p^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^</div^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^<div class="content"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^<div class="card"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<h2^>Welcome to SNTCH Desktop^</h2^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<p^>This is the desktop version of the SNTCH classroom management application.^</p^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<p^>^<strong^>Features:^</strong^> Session management, attendance, grading, reports^</p^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^</div^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^<div class="card"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<h3^>Quick Actions^</h3^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<button class="btn" onclick="alert('Create Session')"^>Create Session^</button^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<button class="btn" style="margin-left: 8px;" onclick="alert('Take Attendance')"^>Take Attendance^</button^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<button class="btn" style="margin-left: 8px;" onclick="alert('Grade Submissions')"^>Grade Submissions^</button^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^</div^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^<div class="card"^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<h3^>System Status^</h3^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<p^>ESP32 Controller: ^<span style="color: #34D399;"^>● Online^</span^>^</p^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<p^>Connected Devices: 8^</p^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo       ^<p^>Storage: 42% used^</p^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo     ^</div^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo   ^</div^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo ^</body^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
    echo ^</html^> >> "%FRONTEND_DIR%\applications\desktop-app\index.html"
)

echo %GREEN%[OK]%NC% Environment prepared

:start_backend
if "%MODE%"=="preview" goto :start_frontend
if "%HAS_NODE%"=="false" (
    echo %YELLOW%[WARN]%NC% Skipping backend (Node.js not available)
    goto :start_frontend
)

echo %BLUE%[INFO]%NC% Starting backend server...

echo const http = require('http'); > "%BACKEND_DIR%\server.js"
echo const fs = require('fs'); >> "%BACKEND_DIR%\server.js"
echo const path = require('path'); >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo const PORT = process.env.PORT || 8081; >> "%BACKEND_DIR%\server.js"
echo const FRONTEND_DIR = process.env.FRONTEND_DIR || '..\frontend'; >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo const server = http.createServer((req, res) => { >> "%BACKEND_DIR%\server.js"
echo     res.setHeader('Access-Control-Allow-Origin', '*'); >> "%BACKEND_DIR%\server.js"
echo     res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS'); >> "%BACKEND_DIR%\server.js"
echo     res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization'); >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo     if (req.method === 'OPTIONS') { >> "%BACKEND_DIR%\server.js"
echo         res.writeHead(204); >> "%BACKEND_DIR%\server.js"
echo         res.end(); >> "%BACKEND_DIR%\server.js"
echo         return; >> "%BACKEND_DIR%\server.js"
echo     } >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo     if (req.url.startsWith('/api/')) { >> "%BACKEND_DIR%\server.js"
echo         res.setHeader('Content-Type', 'application/json'); >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo         if (req.url === '/api/health' && req.method === 'GET') { >> "%BACKEND_DIR%\server.js"
echo             res.writeHead(200); >> "%BACKEND_DIR%\server.js"
echo             res.end(JSON.stringify({ ok: true, status: 'healthy', timestamp: Date.now() })); >> "%BACKEND_DIR%\server.js"
echo             return; >> "%BACKEND_DIR%\server.js"
echo         } >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo         if (req.url === '/api/simulation/state' && req.method === 'GET') { >> "%BACKEND_DIR%\server.js"
echo             res.writeHead(200); >> "%BACKEND_DIR%\server.js"
echo             res.end(JSON.stringify({ running: true, time: Date.now() })); >> "%BACKEND_DIR%\server.js"
echo             return; >> "%BACKEND_DIR%\server.js"
echo         } >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo         res.writeHead(404); >> "%BACKEND_DIR%\server.js"
echo         res.end(JSON.stringify({ ok: false, error: { code: 'NOT_FOUND' } })); >> "%BACKEND_DIR%\server.js"
echo         return; >> "%BACKEND_DIR%\server.js"
echo     } >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo     let filePath = path.join(FRONTEND_DIR, req.url === '/' ? 'index.html' : req.url); >> "%BACKEND_DIR%\server.js"
echo     const ext = path.extname(filePath); >> "%BACKEND_DIR%\server.js"
echo     const mimeTypes = { >> "%BACKEND_DIR%\server.js"
echo         '.html': 'text/html', >> "%BACKEND_DIR%\server.js"
echo         '.js': 'application/javascript', >> "%BACKEND_DIR%\server.js"
echo         '.css': 'text/css', >> "%BACKEND_DIR%\server.js"
echo         '.json': 'application/json', >> "%BACKEND_DIR%\server.js"
echo         '.png': 'image/png', >> "%BACKEND_DIR%\server.js"
echo         '.jpg': 'image/jpeg', >> "%BACKEND_DIR%\server.js"
echo         '.svg': 'image/svg+xml', >> "%BACKEND_DIR%\server.js"
echo         '.ico': 'image/x-icon' >> "%BACKEND_DIR%\server.js"
echo     }; >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo     fs.readFile(filePath, (err, content) => { >> "%BACKEND_DIR%\server.js"
echo         if (err) { >> "%BACKEND_DIR%\server.js"
echo             if (err.code === 'ENOENT') { >> "%BACKEND_DIR%\server.js"
echo                 fs.readFile(path.join(FRONTEND_DIR, 'index.html'), (err, content) => { >> "%BACKEND_DIR%\server.js"
echo                     if (err) { >> "%BACKEND_DIR%\server.js"
echo                         res.writeHead(500); >> "%BACKEND_DIR%\server.js"
echo                         res.end('Server Error'); >> "%BACKEND_DIR%\server.js"
echo                     } else { >> "%BACKEND_DIR%\server.js"
echo                         res.writeHead(200, { 'Content-Type': 'text/html' }); >> "%BACKEND_DIR%\server.js"
echo                         res.end(content); >> "%BACKEND_DIR%\server.js"
echo                     } >> "%BACKEND_DIR%\server.js"
echo                 }); >> "%BACKEND_DIR%\server.js"
echo             } else { >> "%BACKEND_DIR%\server.js"
echo                 res.writeHead(500); >> "%BACKEND_DIR%\server.js"
echo                 res.end('Server Error'); >> "%BACKEND_DIR%\server.js"
echo             } >> "%BACKEND_DIR%\server.js"
echo         } else { >> "%BACKEND_DIR%\server.js"
echo             res.writeHead(200, { 'Content-Type': mimeTypes[ext] || 'application/octet-stream' }); >> "%BACKEND_DIR%\server.js"
echo             res.end(content); >> "%BACKEND_DIR%\server.js"
echo         } >> "%BACKEND_DIR%\server.js"
echo     }); >> "%BACKEND_DIR%\server.js"
echo }); >> "%BACKEND_DIR%\server.js"
echo. >> "%BACKEND_DIR%\server.js"
echo server.listen(PORT, () => { >> "%BACKEND_DIR%\server.js"
echo     console.log('Backend server running on http://localhost:' + PORT); >> "%BACKEND_DIR%\server.js"
echo }); >> "%BACKEND_DIR%\server.js"

cd /d "%BACKEND_DIR%"
start "View Engine Backend" /b node server.js > "%LOGS_DIR%\backend.log" 2>&1

REM Wait for backend
timeout /t 2 /nobreak >nul

curl -s "http://localhost:%BACKEND_PORT%/api/health" >nul 2>&1
if not errorlevel 1 (
    echo %GREEN%[OK]%NC% Backend server started on port %BACKEND_PORT%
) else (
    echo %YELLOW%[WARN]%NC% Backend server may not be ready
)

:start_frontend
echo %BLUE%[INFO]%NC% Starting frontend server...

if "%HAS_NODE%"=="true" (
    echo const http = require('http'); > "%FRONTEND_DIR%\server.js"
    echo const fs = require('fs'); >> "%FRONTEND_DIR%\server.js"
    echo const path = require('path'); >> "%FRONTEND_DIR%\server.js"
    echo. >> "%FRONTEND_DIR%\server.js"
    echo const PORT = process.env.PORT || 8080; >> "%FRONTEND_DIR%\server.js"
    echo const DIR = __dirname; >> "%FRONTEND_DIR%\server.js"
    echo. >> "%FRONTEND_DIR%\server.js"
    echo const mimeTypes = { >> "%FRONTEND_DIR%\server.js"
    echo     '.html': 'text/html', >> "%FRONTEND_DIR%\server.js"
    echo     '.js': 'application/javascript', >> "%FRONTEND_DIR%\server.js"
    echo     '.mjs': 'application/javascript', >> "%FRONTEND_DIR%\server.js"
    echo     '.css': 'text/css', >> "%FRONTEND_DIR%\server.js"
    echo     '.json': 'application/json', >> "%FRONTEND_DIR%\server.js"
    echo     '.png': 'image/png', >> "%FRONTEND_DIR%\server.js"
    echo     '.jpg': 'image/jpeg', >> "%FRONTEND_DIR%\server.js"
    echo     '.svg': 'image/svg+xml', >> "%FRONTEND_DIR%\server.js"
    echo     '.ico': 'image/x-icon', >> "%FRONTEND_DIR%\server.js"
    echo     '.wasm': 'application/wasm' >> "%FRONTEND_DIR%\server.js"
    echo }; >> "%FRONTEND_DIR%\server.js"
    echo. >> "%FRONTEND_DIR%\server.js"
    echo const server = http.createServer((req, res) => { >> "%FRONTEND_DIR%\server.js"
    echo     res.setHeader('Access-Control-Allow-Origin', '*'); >> "%FRONTEND_DIR%\server.js"
    echo. >> "%FRONTEND_DIR%\server.js"
    echo     let filePath = path.join(DIR, req.url === '/' ? 'index.html' : req.url); >> "%FRONTEND_DIR%\server.js"
    echo. >> "%FRONTEND_DIR%\server.js"
    echo     fs.readFile(filePath, (err, content) => { >> "%FRONTEND_DIR%\server.js"
    echo         if (err) { >> "%FRONTEND_DIR%\server.js"
    echo             if (err.code === 'ENOENT') { >> "%FRONTEND_DIR%\server.js"
    echo                 fs.readFile(path.join(DIR, 'index.html'), (err, content) => { >> "%FRONTEND_DIR%\server.js"
    echo                     if (err) { >> "%FRONTEND_DIR%\server.js"
    echo                         res.writeHead(404); >> "%FRONTEND_DIR%\server.js"
    echo                         res.end('Not Found'); >> "%FRONTEND_DIR%\server.js"
    echo                     } else { >> "%FRONTEND_DIR%\server.js"
    echo                         res.writeHead(200, { 'Content-Type': 'text/html' }); >> "%FRONTEND_DIR%\server.js"
    echo                         res.end(content); >> "%FRONTEND_DIR%\server.js"
    echo                     } >> "%FRONTEND_DIR%\server.js"
    echo                 }); >> "%FRONTEND_DIR%\server.js"
    echo             } else { >> "%FRONTEND_DIR%\server.js"
    echo                 res.writeHead(500); >> "%FRONTEND_DIR%\server.js"
    echo                 res.end('Server Error'); >> "%FRONTEND_DIR%\server.js"
    echo             } >> "%FRONTEND_DIR%\server.js"
    echo         } else { >> "%FRONTEND_DIR%\server.js"
    echo             const ext = path.extname(filePath); >> "%FRONTEND_DIR%\server.js"
    echo             res.writeHead(200, { 'Content-Type': mimeTypes[ext] || 'application/octet-stream' }); >> "%FRONTEND_DIR%\server.js"
    echo             res.end(content); >> "%FRONTEND_DIR%\server.js"
    echo         } >> "%FRONTEND_DIR%\server.js"
    echo     }); >> "%FRONTEND_DIR%\server.js
    echo }); >> "%FRONTEND_DIR%\server.js"
    echo. >> "%FRONTEND_DIR%\server.js"
    echo server.listen(PORT, () => { >> "%FRONTEND_DIR%\server.js"
    echo     console.log('Frontend server running on http://localhost:' + PORT); >> "%FRONTEND_DIR%\server.js"
    echo }); >> "%FRONTEND_DIR%\server.js"

    cd /d "%FRONTEND_DIR%"
    start "View Engine Frontend" /b node server.js > "%LOGS_DIR%\frontend.log" 2>&1
) else (
    cd /d "%FRONTEND_DIR%"
    start "View Engine Frontend" /b python -m http.server %PORT% > "%LOGS_DIR%\frontend.log" 2>&1
)

REM Wait for frontend
timeout /t 2 /nobreak >nul

curl -s "http://localhost:%PORT%" >nul 2>&1
if not errorlevel 1 (
    echo %GREEN%[OK]%NC% Frontend server started on port %PORT%
) else (
    echo %YELLOW%[WARN]%NC% Frontend server may not be ready
)

:open_browser
echo %BLUE%[INFO]%NC% Opening browser...
start "http://localhost:%PORT%"

echo.
echo %GREEN%[OK]%NC% View Engine is running!
echo   %CYAN%Frontend:%NC% http://localhost:%PORT%
if "%HAS_NODE%"=="true" if "%MODE%" NEQ "preview" echo   %CYAN%Backend:%NC%  http://localhost:%BACKEND_PORT%
echo   %CYAN%Logs:%NC%     %LOGS_DIR%
echo.
echo Press Ctrl+C to stop...

REM Keep running
:wait_loop
timeout /t 1 /nobreak >nul
goto :wait_loop

:stop_processes
echo %BLUE%[INFO]%NC% Stopping View Engine processes...

REM Kill processes on our ports
for /f "tokens=5" %%a in ('netstat -ano ^| findstr ":%PORT% :%BACKEND_PORT%"') do (
    taskkill /F /PID %%a >nul 2>&1
)

REM Kill node/python processes
taskkill /F /IM node.exe /FI "WINDOWTITLE eq View Engine*" >nul 2>&1
taskkill /F /IM python.exe /FI "WINDOWTITLE eq View Engine*" >nul 2>&1

echo %GREEN%[OK]%NC% All processes stopped
exit /b 0