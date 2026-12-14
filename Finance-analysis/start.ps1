# ---------------------------------------------------------------------------
#  SpendWise — запуск однією командою (Windows PowerShell)
#
#    .\start.ps1             зібрати (за потреби) і запустити на http://localhost:8080
#    .\start.ps1 -Rebuild    примусово перезібрати
#    .\start.ps1 -Test       запустити автотести
#    .\start.ps1 -Docker     запустити в Docker разом із PostgreSQL
#    .\start.ps1 -Reset      видалити локальну базу (./data) і створити демо-дані заново
#
#  Найпростіше — двічі клацнути start.bat.
# ---------------------------------------------------------------------------
param(
    [switch]$Rebuild,
    [switch]$Test,
    [switch]$Docker,
    [switch]$Reset
)
# 'Continue': у Windows PowerShell 5.1 вивід native-команд у stderr інакше вважається помилкою
$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Set-Location -Path $PSScriptRoot
$Root = $PSScriptRoot
$Jar = Join-Path $Root 'target\spendwise.jar'
$Port = if ($env:PORT) { $env:PORT } else { '8080' }

function Fail($msg) { Write-Host "X $msg" -ForegroundColor Red; Read-Host 'Натисніть Enter, щоб закрити'; exit 1 }
function Info($msg) { Write-Host "* $msg" -ForegroundColor Cyan }

if ($Reset) {
    if (Test-Path (Join-Path $Root 'data')) { Remove-Item -Recurse -Force (Join-Path $Root 'data') }
    Info 'Локальну базу видалено — демо-дані буде створено заново.'
}

if ($Docker) {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { Fail 'Docker не знайдено. Встановіть Docker Desktop.' }
    docker compose up --build
    exit $LASTEXITCODE
}

# --- Java 17+
$java = $null
if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) { $java = Join-Path $env:JAVA_HOME 'bin\java.exe' }
elseif (Get-Command java -ErrorAction SilentlyContinue) { $java = (Get-Command java).Source }
if (-not $java) { Fail 'Не знайдено Java. Встановіть JDK 17+ (https://adoptium.net) і повторіть, або запустіть .\start.ps1 -Docker' }

$verLine = (& $java -version 2>&1 | Select-Object -First 1).ToString()
$ver = if ($verLine -match '"([^"]+)"') { $Matches[1] } else { '0' }
$parts = $ver.Split('.')
$major = if ($parts[0] -eq '1') { [int]$parts[1] } else { [int]($parts[0] -replace '[^0-9].*$', '') }
if ($major -lt 17) { Fail "Потрібна Java 17+, а знайдено $ver ($java)." }
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = Split-Path (Split-Path $java -Parent) -Parent }
Info "Java $ver"

$mvnw = Join-Path $Root 'mvnw.cmd'

if ($Test) {
    & $mvnw -B '-Dskip.frontend=true' test
    exit $LASTEXITCODE
}

# --- Збірка лише за потреби
$needBuild = $Rebuild -or -not (Test-Path $Jar)
if (-not $needBuild) {
    $jarTime = (Get-Item $Jar).LastWriteTime
    $paths = @('pom.xml', 'src\main', 'frontend\src', 'frontend\index.html', 'frontend\package.json', 'frontend\vite.config.ts') |
        ForEach-Object { Join-Path $Root $_ } | Where-Object { Test-Path $_ }
    $newer = Get-ChildItem -Path $paths -Recurse -File | Where-Object { $_.LastWriteTime -gt $jarTime } | Select-Object -First 1
    $needBuild = [bool]$newer
}
if ($needBuild) {
    Write-Host '> Збірка SpendWise (бекенд Java + фронтенд React)...' -ForegroundColor White
    Info 'Перший запуск завантажує Maven, Node.js і залежності — це може зайняти кілька хвилин.'
    & $mvnw -B -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { Fail 'Збірка не вдалася — див. повідомлення вище.' }
} else {
    Info 'Збірка актуальна (.\start.ps1 -Rebuild — щоб перезібрати)'
}

$inUse = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
if ($inUse) { Fail "Порт $Port уже зайнятий. Задайте інший: `$env:PORT=8081; .\start.ps1" }

$url = "http://localhost:$Port"
Write-Host "> Запуск сервера на $url" -ForegroundColor White

# Окремий фоновий процес чекає готовності сервера й відкриває браузер
Start-Job -ScriptBlock {
    param($u)
    for ($i = 0; $i -lt 180; $i++) {
        try { Invoke-WebRequest -UseBasicParsing -Uri "$u/api/health" -TimeoutSec 2 | Out-Null; Start-Process $u; break } catch { Start-Sleep -Seconds 1 }
    }
} -ArgumentList $url | Out-Null

Write-Host @"

  ==============================================================
    SpendWise: $url

    Демо-акаунти (пароль Demo1234!):
      andriana@spendwise.demo   andrii@spendwise.demo
      lev@spendwise.demo        maria@spendwise.demo
    Адміністратор: admin@spendwise.demo / Admin1234!

    Тестова пошта:  $url/mailbox
    Swagger:        $url/swagger-ui.html
    Зупинити: Ctrl+C
  ==============================================================

"@

$javaArgs = @()
if ($env:JAVA_OPTS) { $javaArgs += $env:JAVA_OPTS.Split(' ') }
$javaArgs += "-Dserver.port=$Port", '-Dfile.encoding=UTF-8', '-jar', $Jar
& $java @javaArgs
