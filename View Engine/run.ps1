<#>
.SYNOPSIS
    SNTCH View Engine Launcher for Windows PowerShell

.DESCRIPTION
    Launches the SNTCH View Engine with various modes for system preview, simulation, and design evaluation.

.PARAMETER Mode
    Launch mode: Preview, Simulation, Hardware, Software, Integration (default), Debug

.PARAMETER Stop
    Stop all running View Engine processes

.PARAMETER Help
    Show help message

.EXAMPLE
    .\run.ps1
    .\run.ps1 -Mode Hardware -Debug
    .\run.ps1 -Stop
#>

param(
    [ValidateSet('Preview', 'Simulation', 'Hardware', 'Software', 'Integration', 'Debug')]
    [string]$Mode = 'Integration',
    [switch]$Stop,
    [switch]$Help
)

if ($Help) {
    Write-Host @"
SNTCH View Engine Launcher (PowerShell)

Usage: .\run.ps1 [OPTIONS]

Options:
  -Mode <Mode>     Launch mode: Preview, Simulation, Hardware, Software, Integration (default), Debug
  -Stop            Stop all running View Engine processes
  -Help            Show this help message

Examples:
  .\run.ps1                           # Full integration mode
  .\run.ps1 -Mode Preview             # Static preview only
  .\run.ps1 -Mode Hardware -Debug     # Hardware sim with debug
  .\run.ps1 -Stop                     # Stop all processes

The View Engine will be available at http://localhost:8080
"@
    exit 0
}

$ViewEngineDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
$ProjectRoot = Split-Path -Parent $ViewEngineDir
$FrontendDir = Join-Path $ViewEngineDir "frontend"
$BackendDir = Join-Path $ViewEngineDir "backend"
$LogsDir = Join-Path $ViewEngineDir "logs"
$Port = 8080
$BackendPort = 8081

function Write-Log {
    param([string]$Message, [string]$Level = 'INFO')
    $colors = @{ INFO = 'Cyan'; OK = 'Green'; WARN = 'Yellow'; ERROR = 'Red' }
    $color = $colors[$Level]
    Write-Host "[$Level] $Message" -ForegroundColor $color
}

function Check-Dependencies {
    Write-Log "Checking dependencies..."

    $hasNode = $false
    $hasPython = $false

    if (Get-Command node -ErrorAction SilentlyContinue) {
        $nodeVersion = node --version
        Write-Log "Node.js found: $nodeVersion" 'OK'
        $hasNode = $true
    } else {
        Write-Log "Node.js not found (backend features disabled)" 'WARN'
    }

    if (Get-Command python -ErrorAction SilentlyContinue) {
        $pyVersion = python --version
        Write-Log "Python found: $pyVersion" 'OK'
        $hasPython = $true
    } else {
        Write-Log "Python not found (advanced simulation disabled)" 'WARN'
    }

    return @{ HasNode = $hasNode; HasPython = $hasPython }
}

function Stop-Processes {
    Write-Log "Stopping View Engine processes..."

    # Stop processes on our ports
    $ports = @($Port, $BackendPort)
    foreach ($p in $ports) {
        $process = Get-NetTCPConnection -LocalPort $p -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty OwningProcess
        if ($process) {
            Stop-Process -Id $process -Force -ErrorAction SilentlyContinue
            Write-Log "Stopped process on port $p"
        }
    }

    # Kill any View Engine related processes
    Get-Process -Name "node" -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "*view-engine*" -or $_.Path -like "*simulation*" } | Stop-Process -Force -ErrorAction SilentlyContinue
    Get-Process -Name "python" -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "*view-engine*" } | Stop-Process -Force -ErrorAction SilentlyContinue

    Write-Log "All processes stopped" 'OK'
}

if ($Stop) {
    Stop-Processes
    exit 0
}

$deps = Check-Dependencies

function Prepare-Environment {
    Write-Log "Preparing environment..."

    New-Item -ItemType Directory -Force -Path $LogsDir | Out-Null
    New-Item -ItemType Directory -Force -Path (Join-Path $FrontendDir "applications\desktop-app") | Out-Null
    New-Item -ItemType Directory -Force -Path (Join-Path $FrontendDir "applications\mobile-app") | Out-Null

    # Copy existing assets
    $assets = @(
        @{ Src = Join-Path $ProjectRoot "user-resources\prototypes\sntch-prototype.html"; Dest = Join-Path $FrontendDir "applications\mobile-app\index.html" },
        @{ Src = Join-Path $ProjectRoot "hardware\panel-preview.html"; Dest = Join-Path $FrontendDir "applications\hardware-sim.html" },
        @{ Src = Join-Path $ProjectRoot "hardware\panel-preview-driver.js"; Dest = Join-Path $FrontendDir "applications\panel-preview-driver.js" },
        @{ Src = Join-Path $ProjectRoot "hardware\config.json"; Dest = Join-Path $FrontendDir "applications\config.json" },
        @{ Src = Join-Path $ProjectRoot "hardware\config.js"; Dest = Join-Path $FrontendDir "applications\config.js" },
        @{ Src = Join-Path $ProjectRoot "hardware\SNTCH_Hardware_Faces_UI_Preview.html"; Dest = Join-Path $FrontendDir "applications\hw-faces.html" }
    )

    foreach ($asset in $assets) {
        if (Test-Path $asset.Src) {
            Copy-Item $asset.Src $asset.Dest -Force -ErrorAction SilentlyContinue
        }
    }

    # Create desktop app entry
    $desktopHtml = @"
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>SNTCH Desktop App</title>
  <style>
    body { margin: 0; font-family: 'Roboto Condensed', sans-serif; background: #F2F8F4; height: 100vh; display: flex; flex-direction: column; }
    .header { background: linear-gradient(135deg, #14532D 0%, #10281D 100%); color: white; padding: 20px; }
    .content { flex: 1; padding: 20px; overflow: auto; }
    .card { background: white; border: 1px solid #DCE9E0; border-radius: 14px; padding: 20px; margin-bottom: 16px; }
    .btn { background: #14532D; color: white; border: none; padding: 12px 24px; border-radius: 14px; font-weight: 600; cursor: pointer; }
    .btn:hover { background: #10281D; }
  </style>
</head>
<body>
  <div class="header">
    <h1>SNTCH Desktop Application</h1>
    <p>Teacher Dashboard — Classroom Management</p>
  </div>
  <div class="content">
    <div class="card">
      <h2>Welcome to SNTCH Desktop</h2>
      <p>This is the desktop version of the SNTCH classroom management application.</p>
      <p><strong>Features:</strong> Session management, attendance, grading, reports</p>
    </div>
    <div class="card">
      <h3>Quick Actions</h3>
      <button class="btn" onclick="alert('Create Session')">Create Session</button>
      <button class="btn" style="margin-left: 8px;" onclick="alert('Take Attendance')">Take Attendance</button>
      <button class="btn" style="margin-left: 8px;" onclick="alert('Grade Submissions')">Grade Submissions</button>
    </div>
    <div class="card">
      <h3>System Status</h3>
      <p>ESP32 Controller: <span style="color: #34D399;">● Online</span></p>
      <p>Connected Devices: 8</p>
      <p>Storage: 42% used</p>
    </div>
  </div>
</body>
</html>
"@

    $desktopDir = Join-Path $FrontendDir "applications\desktop-app"
    New-Item -ItemType Directory -Force -Path $desktopDir | Out-Null
    Set-Content -Path (Join-Path $desktopDir "index.html") -Value $desktopHtml -Encoding UTF8

    Write-Log "Environment prepared" 'OK'
}

function Start-Backend {
    if (-not $deps.HasNode) {
        Write-Log "Skipping backend (Node.js not available)" 'WARN'
        return
    }

    Write-Log "Starting backend server..."

    $serverJs = @"
const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = process.env.PORT || 8081;
const FRONTEND_DIR = process.env.FRONTEND_DIR || '../frontend';

const server = http.createServer((req, res) => {
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');

    if (req.method === 'OPTIONS') {
        res.writeHead(204);
        res.end();
        return;
    }

    if (req.url.startsWith('/api/')) {
        res.setHeader('Content-Type', 'application/json');

        if (req.url === '/api/health' && req.method === 'GET') {
            res.writeHead(200);
            res.end(JSON.stringify({ ok: true, status: 'healthy', timestamp: Date.now() }));
            return;
        }

        if (req.url === '/api/simulation/state' && req.method === 'GET') {
            res.writeHead(200);
            res.end(JSON.stringify({ running: true, time: Date.now() }));
            return;
        }

        res.writeHead(404);
        res.end(JSON.stringify({ ok: false, error: { code: 'NOT_FOUND' } }));
        return;
    }

    let filePath = path.join(FRONTEND_DIR, req.url === '/' ? 'index.html' : req.url);
    const ext = path.extname(filePath);
    const mimeTypes = {
        '.html': 'text/html',
        '.js': 'application/javascript',
        '.css': 'text/css',
        '.json': 'application/json',
        '.png': 'image/png',
        '.jpg': 'image/jpeg',
        '.svg': 'image/svg+xml',
        '.ico': 'image/x-icon'
    };

    fs.readFile(filePath, (err, content) => {
        if (err) {
            if (err.code === 'ENOENT') {
                fs.readFile(path.join(FRONTEND_DIR, 'index.html'), (err, content) => {
                    if (err) {
                        res.writeHead(500);
                        res.end('Server Error');
                    } else {
                        res.writeHead(200, { 'Content-Type': 'text/html' });
                        res.end(content);
                    }
                });
            } else {
                res.writeHead(500);
                res.end('Server Error');
            }
        } else {
            res.writeHead(200, { 'Content-Type': mimeTypes[ext] || 'application/octet-stream' });
            res.end(content);
        }
    });
});

server.listen(PORT, () => {
    console.log(`Backend server running on http://localhost:` + PORT);
});
"@

    Set-Content -Path (Join-Path $BackendDir "server.js") -Value $serverJs -Encoding UTF8

    $backendProcess = Start-Process node -ArgumentList "server.js" -WorkingDirectory $BackendDir -RedirectStandardOutput (Join-Path $LogsDir "backend.log") -RedirectStandardError (Join-Path $LogsDir "backend.err") -PassThru
    $backendProcess.Id | Out-File (Join-Path $LogsDir "backend.pid")

    Start-Sleep -Seconds 2

    try {
        $response = Invoke-WebRequest -Uri "http://localhost:$BackendPort/api/health" -Method GET -UseBasicParsing -ErrorAction Stop
        if ($response.StatusCode -eq 200) {
            Write-Log "Backend server started on port $BackendPort" 'OK'
        }
    } catch {
        Write-Log "Backend server may not be ready" 'WARN'
    }
}

function Start-Frontend {
    Write-Log "Starting frontend server..."

    if ($deps.HasNode) {
        $serverJs = @"
const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = process.env.PORT || 8080;
const DIR = __dirname;

const mimeTypes = {
    '.html': 'text/html',
    '.js': 'application/javascript',
    '.mjs': 'application/javascript',
    '.css': 'text/css',
    '.json': 'application/json',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.svg': 'image/svg+xml',
    '.ico': 'image/x-icon',
    '.wasm': 'application/wasm'
};

const server = http.createServer((req, res) => {
    res.setHeader('Access-Control-Allow-Origin', '*');

    let filePath = path.join(DIR, req.url === '/' ? 'index.html' : req.url);

    fs.readFile(filePath, (err, content) => {
        if (err) {
            if (err.code === 'ENOENT') {
                fs.readFile(path.join(DIR, 'index.html'), (err, content) => {
                    if (err) {
                        res.writeHead(404);
                        res.end('Not Found');
                    } else {
                        res.writeHead(200, { 'Content-Type': 'text/html' });
                        res.end(content);
                    }
                });
            } else {
                res.writeHead(500);
                res.end('Server Error');
            }
        } else {
            const ext = path.extname(filePath);
            res.writeHead(200, { 'Content-Type': mimeTypes[ext] || 'application/octet-stream' });
            res.end(content);
        }
    });
});

server.listen(PORT, () => {
    console.log(`Frontend server running on http://localhost:` + PORT);
});
"@

        Set-Content -Path (Join-Path $FrontendDir "server.js") -Value $serverJs -Encoding UTF8

        $frontendProcess = Start-Process node -ArgumentList "server.js" -WorkingDirectory $FrontendDir -RedirectStandardOutput (Join-Path $LogsDir "frontend.log") -RedirectStandardError (Join-Path $LogsDir "frontend.err") -PassThru
    } else {
        $frontendProcess = Start-Process python -ArgumentList "-m http.server $Port" -WorkingDirectory $FrontendDir -RedirectStandardOutput (Join-Path $LogsDir "frontend.log") -RedirectStandardError (Join-Path $LogsDir "frontend.err") -PassThru
    }

    $frontendProcess.Id | Out-File (Join-Path $LogsDir "frontend.pid")

    Start-Sleep -Seconds 2

    try {
        $response = Invoke-WebRequest -Uri "http://localhost:$Port" -Method GET -UseBasicParsing -ErrorAction Stop
        if ($response.StatusCode -eq 200) {
            Write-Log "Frontend server started on port $Port" 'OK'
        }
    } catch {
        Write-Log "Frontend server may not be ready" 'WARN'
    }
}

function Open-Browser {
    Write-Log "Opening browser..."
    Start-Process "http://localhost:$Port"
}

# Main
Write-Host @"
╔═══════════════════════════════════════════════════════════╗
║           SNTCH View Engine Launcher                       ║
║     Interactive System Preview & Simulation                ║
╚═══════════════════════════════════════════════════════════╝
"@ -ForegroundColor Cyan

if ($Mode -eq 'Preview') {
    $deps.HasNode = $false
}

Prepare-Environment

if ($Mode -ne 'Preview') {
    Start-Backend
}

Start-Frontend
Open-Browser

Write-Host ""
Write-Log "View Engine is running!" 'OK'
Write-Host "  Frontend: http://localhost:$Port" -ForegroundColor Cyan
if ($deps.HasNode -and $Mode -ne 'Preview') {
    Write-Host "  Backend:  http://localhost:$BackendPort" -ForegroundColor Cyan
}
Write-Host "  Logs:     $LogsDir" -ForegroundColor Cyan
Write-Host ""
Write-Host "Press Ctrl+C to stop..."

# Wait for interrupt
try {
    while ($true) { Start-Sleep -Seconds 1 }
} catch {
    Write-Host ""
    Write-Log "Shutting down..."
    Stop-Processes
}