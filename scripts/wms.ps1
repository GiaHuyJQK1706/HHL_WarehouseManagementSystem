<#
.SYNOPSIS
    Tiện ích dev cho WMS trên Windows (PowerShell 5.1 / 7) với Docker Desktop.

.DESCRIPTION
    Chạy từ thư mục gốc repo trong terminal PowerShell của VS Code:
        .\scripts\wms.ps1 <lệnh> [tham số]
    Nếu bị chặn: powershell -ExecutionPolicy Bypass -File .\scripts\wms.ps1 <lệnh>

.EXAMPLE
    .\scripts\wms.ps1 doctor
    .\scripts\wms.ps1 up
    .\scripts\wms.ps1 logs wms-db
#>
param(
    [Parameter(Position = 0)]
    [ValidateSet('help', 'doctor', 'up', 'down', 'reset', 'status', 'smoke', 'capacity', 'mail', 'logs', 'psql', 'full', 'full-down')]
    [string]$Command = 'help',

    [Parameter(Position = 1)]
    [string]$Service = ''
)

# 'Continue': Windows PowerShell 5.1 coi stderr của lệnh ngoài (java -version, docker) là lỗi nếu để 'Stop'.
# Lỗi thật được xử lý bằng throw và kiểm tra $LASTEXITCODE.
$ErrorActionPreference = 'Continue'
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root

$OnWindows = [System.Environment]::OSVersion.Platform -eq 'Win32NT'
$DockerDesktopExe = if ($OnWindows) { Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe' } else { '' }

function Write-Ok([string]$msg)   { Write-Host "  [OK]   $msg" -ForegroundColor Green }
function Write-Warn([string]$msg) { Write-Host "  [WARN] $msg" -ForegroundColor Yellow }
function Write-Fail([string]$msg) { Write-Host "  [FAIL] $msg" -ForegroundColor Red }
function Write-Step([string]$msg) { Write-Host "==> $msg" -ForegroundColor Cyan }

function Test-Command([string]$name) {
    return [bool](Get-Command $name -ErrorAction SilentlyContinue)
}

# Chạy lệnh ngoài, dừng script nếu exit code khác 0
function Invoke-Native([string]$exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "$exe $($arguments -join ' ') thất bại (exit $LASTEXITCODE)" }
}

function Test-DockerEngine {
    if (-not (Test-Command 'docker')) { return $false }
    & docker info --format '{{.ServerVersion}}' *> $null
    return ($LASTEXITCODE -eq 0)
}

# Docker Desktop chưa chạy thì tự mở và đợi engine sẵn sàng (tối đa 120 giây)
function Initialize-Docker {
    if (Test-DockerEngine) { return }
    if (-not (Test-Command 'docker')) { throw 'Chưa cài Docker. Cài Docker Desktop: winget install Docker.DockerDesktop' }
    if ($OnWindows -and (Test-Path $DockerDesktopExe)) {
        Write-Step 'Docker Desktop chưa chạy, đang mở...'
        Start-Process -FilePath $DockerDesktopExe | Out-Null
        $deadline = (Get-Date).AddSeconds(120)
        while ((Get-Date) -lt $deadline) {
            Start-Sleep -Seconds 3
            if (Test-DockerEngine) { Write-Ok 'Docker Desktop đã sẵn sàng'; return }
            Write-Host '.' -NoNewline
        }
        Write-Host ''
        throw 'Docker Desktop chưa sẵn sàng sau 120 giây. Mở Docker Desktop và kiểm tra lại.'
    }
    throw 'Docker engine không phản hồi. Mở Docker Desktop (hoặc dịch vụ Docker) rồi chạy lại.'
}

function Assert-LinuxEngine {
    $osType = (& docker info --format '{{.OSType}}' 2>$null)
    if ($osType -ne 'linux') {
        throw "Docker đang ở chế độ '$osType' containers. Chuột phải biểu tượng Docker Desktop -> Switch to Linux containers."
    }
}

function Assert-DbRunning {
    $running = (& docker inspect -f '{{.State.Running}}' wms-db 2>$null)
    if ($LASTEXITCODE -ne 0 -or $running -ne 'true') { throw 'Container wms-db chưa chạy. Chạy: .\scripts\wms.ps1 up' }
    $state = (& docker inspect -f '{{.State.Health.Status}}' wms-db 2>$null)
    if ($state -ne 'healthy') { throw "wms-db đang '$state', đợi vài giây rồi chạy lại." }
}

function Wait-Healthy([string[]]$containers, [int]$timeoutSec = 90) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    foreach ($c in $containers) {
        while ($true) {
            $state = (& docker inspect -f '{{.State.Health.Status}}' $c 2>$null)
            if ($state -eq 'healthy') { Write-Ok "$c healthy"; break }
            if ((Get-Date) -gt $deadline) { throw "$c chưa healthy sau $timeoutSec giây (trạng thái: $state). Xem log: .\scripts\wms.ps1 logs $c" }
            Start-Sleep -Seconds 2
        }
    }
}

function Initialize-EnvFile {
    if (-not (Test-Path '.env')) {
        Copy-Item '.env.example' '.env'
        Write-Ok 'Đã tạo .env từ .env.example (không commit .env)'
    }
}

function Get-JavaMajor {
    $line = (& java -version 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -match 'version "' } | Select-Object -First 1)
    if ($line -match 'version "(\d+)') { return [int]$Matches[1] }
    return 0
}

function Invoke-Doctor {
    Write-Step 'Kiểm tra môi trường dev'
    $fail = 0

    if (Test-Command 'java') {
        $major = Get-JavaMajor
        if ($major -eq 21) { Write-Ok "Java $major" } else { Write-Fail "Java $major (cần 21)"; $fail++ }
    } else { Write-Fail 'Chưa có java (winget install EclipseAdoptium.Temurin.21.JDK)'; $fail++ }

    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin'))) { Write-Ok "JAVA_HOME = $env:JAVA_HOME" }
    else { Write-Fail 'JAVA_HOME chưa đặt hoặc sai (mvnw.cmd cần biến này)'; $fail++ }

    if (Test-Command 'node') {
        $nodeVer = (& node -v).TrimStart('v')
        $parts = $nodeVer.Split('.')
        $nodeOk = ([int]$parts[0] -eq 22 -and [int]$parts[1] -ge 18) -or ([int]$parts[0] -eq 24 -and [int]$parts[1] -ge 12) -or ([int]$parts[0] -gt 24)
        if ($nodeOk) { Write-Ok "Node $nodeVer" } else { Write-Fail "Node $nodeVer (cần 22.18+ hoặc 24.12+)"; $fail++ }
    } else { Write-Fail 'Chưa có node (winget install OpenJS.NodeJS.LTS)'; $fail++ }

    if (Test-Command 'git') {
        $autocrlf = (& git config --get core.autocrlf)
        if ($autocrlf -eq 'true') { Write-Warn 'git core.autocrlf = true; nên đặt false (git config --global core.autocrlf false)' }
        else { Write-Ok "git core.autocrlf = $(if ($autocrlf) { $autocrlf } else { '(mặc định)' })" }
    } else { Write-Fail 'Chưa có git'; $fail++ }

    if (Test-Command 'py') { Write-Ok 'Python (py)' }
    elseif (Test-Command 'python') { Write-Ok 'Python (python)' }
    else { Write-Warn 'Chưa có Python (chỉ cần cho lệnh mail)' }

    if (Test-DockerEngine) {
        $ver = (& docker info --format '{{.ServerVersion}} / {{.OSType}} / {{.OperatingSystem}}')
        Write-Ok "Docker engine: $ver"
        $osType = (& docker info --format '{{.OSType}}')
        if ($osType -ne 'linux') { Write-Fail 'Docker Desktop đang dùng Windows containers: chuyển sang Linux containers'; $fail++ }
        & docker compose version *> $null
        if ($LASTEXITCODE -eq 0) { Write-Ok 'docker compose v2' } else { Write-Fail 'Thiếu docker compose v2'; $fail++ }
    } elseif ($OnWindows -and (Test-Path $DockerDesktopExe)) {
        Write-Warn 'Docker Desktop đã cài nhưng chưa chạy (lệnh up sẽ tự mở)'
    } else { Write-Fail 'Docker không phản hồi (winget install Docker.DockerDesktop)'; $fail++ }

    if (Test-Path '.env') { Write-Ok '.env có sẵn' } else { Write-Warn 'Chưa có .env (lệnh up sẽ tự tạo từ .env.example)' }

    if ($OnWindows) {
        foreach ($port in 5432, 1025, 8025, 8080, 5173) {
            $conn = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($conn) {
                $proc = (Get-Process -Id $conn.OwningProcess -ErrorAction SilentlyContinue).ProcessName
                if ($proc -match 'com.docker|wslrelay|vpnkit|docker') { Write-Ok "Cổng $port đang dùng bởi Docker ($proc)" }
                else { Write-Warn "Cổng $port đang bị $proc chiếm" }
            }
        }
    }

    if ($fail -gt 0) { Write-Host ''; Write-Fail "$fail mục cần sửa"; exit 1 }
    Write-Host ''; Write-Ok 'Môi trường sẵn sàng'
}

function Show-Help {
    @'
Cách dùng: .\scripts\wms.ps1 <lệnh> [service]

  doctor     Kiểm tra JDK 21, JAVA_HOME, Node, Git, Python, Docker Desktop (Linux containers), cổng
  up         Mở Docker Desktop nếu cần, tạo .env, bật wms-db + mailpit và đợi healthy
  down       Dừng wms-db + mailpit (giữ dữ liệu)
  reset      Xóa dữ liệu DB (volume) rồi bật lại; Flyway nạp lại khi BE khởi động
  status     Trạng thái container
  smoke      Kiểm tra seed: kỳ vọng 20 | 5950 | 5 | 4 | 30 | 3 (sau khi BE chạy lần đầu)
  capacity   Đối soát sức chứa (0 rows = khớp)
  mail       Gửi 2 mail hoàn hàng mẫu vào Mailpit rồi mở http://localhost:8025
  logs [svc] Xem log (mặc định tất cả; ví dụ: logs wms-db)
  psql       Mở psql trong wms-db
  full       Build và chạy đủ 4 service (FE http://localhost:8081)
  full-down  Dừng đủ 4 service
'@ | Write-Host
}

switch ($Command) {
    'help'   { Show-Help }
    'doctor' { Invoke-Doctor }
    'up' {
        Initialize-Docker; Assert-LinuxEngine; Initialize-EnvFile
        Write-Step 'Bật wms-db + mailpit'
        Invoke-Native 'docker' @('compose', 'up', '-d')
        Wait-Healthy @('wms-db', 'wms-mailpit')
        Write-Host ''
        Write-Host '  DB:      localhost:5432 (wms / wms)'
        Write-Host '  Mailpit: http://localhost:8025'
        Write-Host '  Tiếp theo: cd backend; .\mvnw.cmd spring-boot:run   |   cd frontend; npm run dev'
    }
    'down'   { Initialize-Docker; Invoke-Native 'docker' @('compose', 'down') }
    'reset' {
        Initialize-Docker
        $answer = Read-Host 'Xóa toàn bộ dữ liệu DB local (volume wms-db-data)? Gõ yes để tiếp tục'
        if ($answer -ne 'yes') { Write-Warn 'Đã hủy'; return }
        Invoke-Native 'docker' @('compose', 'down', '-v')
        Invoke-Native 'docker' @('compose', 'up', '-d')
        Wait-Healthy @('wms-db', 'wms-mailpit')
    }
    'status'   { Initialize-Docker; Invoke-Native 'docker' @('compose', '--profile', 'full', 'ps') }
    'smoke'    { Initialize-Docker; Assert-DbRunning; Invoke-Native 'docker' @('exec', 'wms-db', 'psql', '-U', 'wms', '-d', 'wms', '-f', '/scripts/db-smoke.sql') }
    'capacity' { Initialize-Docker; Assert-DbRunning; Invoke-Native 'docker' @('exec', 'wms-db', 'psql', '-U', 'wms', '-d', 'wms', '-f', '/ops/check_capacity.sql') }
    'psql'     { Initialize-Docker; Assert-DbRunning; & docker exec -it wms-db psql -U wms -d wms }
    'mail' {
        Initialize-Docker
        $py = if (Test-Command 'py') { 'py' } elseif (Test-Command 'python') { 'python' } elseif (Test-Command 'python3') { 'python3' } else { $null }
        if (-not $py) { throw 'Chưa có Python (winget install Python.Python.3.13)' }
        Invoke-Native $py @('scripts/send-test-mail.py')
        if ($OnWindows) { Start-Process 'http://localhost:8025' }
    }
    'logs' {
        Initialize-Docker
        $logArgs = @('compose', '--profile', 'full', 'logs', '-f', '--tail', '200')
        if ($Service) { $logArgs += $Service }
        & docker @logArgs
    }
    'full' {
        Initialize-Docker; Assert-LinuxEngine; Initialize-EnvFile
        Invoke-Native 'docker' @('compose', '--profile', 'full', 'up', '-d', '--build')
        Write-Host '  FE: http://localhost:8081   BE: http://localhost:8080/actuator/health'
    }
    'full-down' { Initialize-Docker; Invoke-Native 'docker' @('compose', '--profile', 'full', 'down') }
}
