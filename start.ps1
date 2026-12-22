# Starts Orka: Kafka and a local mailbox in Docker, the six services, and the web app at http://localhost:8080.
# Settings such as a real mail server are in orka.env, which is made on the first start.
# Press Ctrl+C to stop what it started. It rebuilds the services when their code has changed; -Build forces that.
param([switch]$Build)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
# AuthorizationManager only runs when ORKA_AUTHORIZATION_MANAGER in orka.env says so.
$services = 'DefinitionManager', 'RunManager', 'RestService', 'Automata', 'ScriptExecutor', 'NotificationManager'

function Test-Port([int]$Port) {
    $client = New-Object Net.Sockets.TcpClient
    try { $client.Connect('127.0.0.1', $Port); return $true } catch { return $false } finally { $client.Close() }
}
function Wait-Port([int]$Port, [string]$Name, [int]$Seconds = 90) {
    for ($i = 0; $i -lt $Seconds; $i++) {
        if (Test-Port $Port) { return }
        foreach ($s in $started) { if ($s.Process.HasExited) { throw "$($s.Name) stopped. See logs\$($s.Name).log" } }
        Start-Sleep 1
    }
    throw "$Name did not start within $Seconds seconds. See the logs folder."
}
function Start-OrkaService([string]$Name) {
    $p = Start-Process java -ArgumentList '-Xmx512m', '-jar', "$Name\target\$Name-0.0.1-SNAPSHOT.jar" -NoNewWindow -PassThru `
        -RedirectStandardOutput "logs\$Name.log" -RedirectStandardError "logs\$Name.err.log"
    [void]$started.Add([pscustomobject]@{ Name = $Name; Process = $p })
}

# orka.env holds secrets, so git ignores it. A variable that is set already wins over the file.
if (-not (Test-Path orka.env)) {
    $bytes = New-Object byte[] 48
    $random = [Security.Cryptography.RandomNumberGenerator]::Create(); $random.GetBytes($bytes); $random.Dispose()
    @(
        '# Settings for start.cmd. Keep this file to yourself.'
        '# Signs the sign-in cookies. Changing it signs everybody out.'
        "ORKA_JWT_SECRET=$([Convert]::ToBase64String($bytes))"
        ''
        '# Mail stays on this computer (http://localhost:8025) until a mail server is given here. For Gmail, make an'
        '# app password at https://myaccount.google.com/apppasswords and use:'
        '#MAIL_HOST=smtp.gmail.com'
        '#MAIL_PORT=587'
        '#MAIL_USERNAME=you@gmail.com'
        '#MAIL_PASSWORD=the app password'
        '#MAIL_FROM=you@gmail.com'
        '#MAIL_SMTP_AUTH=true'
        '#MAIL_SMTP_STARTTLS=true'
        ''
        '# Only people with an address here can create an account. Leave it out to let anyone.'
        '#ORKA_SIGN_UP_DOMAINS=example.com,example.org'
        ''
        '# Answers permission questions in a service of its own instead of in each service.'
        '#ORKA_AUTHORIZATION_MANAGER=localhost:6060'
    ) | Set-Content orka.env -Encoding ascii
}
# Added to files from before there were secrets. Losing this key means entering all secrets again.
if (-not (Select-String -Path orka.env -Pattern '^\s*ORKA_SECRET_KEY\s*=' -Quiet)) {
    $bytes = New-Object byte[] 48
    $random = [Security.Cryptography.RandomNumberGenerator]::Create(); $random.GetBytes($bytes); $random.Dispose()
    Add-Content orka.env -Encoding ascii -Value @('', '# Encrypts the secrets that people keep for their scripts. Without it they cannot be read again.', "ORKA_SECRET_KEY=$([Convert]::ToBase64String($bytes))")
}
foreach ($line in Get-Content orka.env) {
    if ($line -match '^\s*([A-Z_]+)\s*=\s*(.*?)\s*$' -and -not [Environment]::GetEnvironmentVariable($Matches[1])) {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2])
    }
}
if ($env:ORKA_AUTHORIZATION_MANAGER) { $services += 'AuthorizationManager' }
$env:MAIL_ENABLED = 'true'
$localMail = -not $env:MAIL_HOST
$env:VITE_LOCAL_MAILBOX = if ($localMail) { 'http://localhost:8025' } else { '' }

function Start-Container([string]$Name, [string[]]$Options) {
    $names = & docker ps -a --format '{{.Names}}'
    if ($LASTEXITCODE -ne 0) { throw 'Docker is not running. Start Docker Desktop and try again.' }
    if ($names -contains $Name) { & docker start $Name | Out-Null } else { & docker run -d --name $Name @Options | Out-Null }
    if ($LASTEXITCODE -ne 0) { throw "$Name did not start." }
    [void]$containers.Add($Name)
}

$started = New-Object Collections.ArrayList
$containers = New-Object Collections.ArrayList
$web = $null
foreach ($port in 4536, 9090, 7070, 4646, 8080) { if (Test-Port $port) { throw "Port $port is in use. Orka may already be running at http://localhost:8080" } }
if (-not (Test-Port 5432)) { throw 'PostgreSQL is not running on port 5432.' }

try {
    # Built files that are missing or older than the code need a build.
    $newest = (Get-ChildItem (@($services) + 'common-grammar' | ForEach-Object { "$_\src\main"; "$_\pom.xml" }) -Recurse -File | Measure-Object LastWriteTime -Maximum).Maximum
    $stale = $services | Where-Object { $jar = "$_\target\$_-0.0.1-SNAPSHOT.jar"; -not (Test-Path $jar) -or (Get-Item $jar).LastWriteTime -lt $newest }
    if ($Build -or $stale) {
        Write-Host 'Building the services...'
        & .\mvnw.cmd -q -T 4 package '-Dmaven.test.skip=true'
        # An editor that compiles into the same folders at the same moment can break a build. Then it works the second time.
        if ($LASTEXITCODE -ne 0) { Write-Host 'Building once more...'; & .\mvnw.cmd -q -T 4 package '-Dmaven.test.skip=true' }
        if ($LASTEXITCODE -ne 0) { throw 'The build failed.' }
    }
    if (-not (Test-Path frontend\node_modules)) {
        Push-Location frontend; & npm.cmd install; $code = $LASTEXITCODE; Pop-Location
        if ($code -ne 0) { throw 'npm install failed.' }
    }
    if (-not (Test-Port 9092)) {
        Write-Host 'Starting Kafka...'
        Start-Container orka-kafka @('-p', '127.0.0.1:9092:9092', '-e', 'KAFKA_NODE_ID=1', '-e', 'KAFKA_PROCESS_ROLES=broker,controller',
            '-e', 'KAFKA_CONTROLLER_QUORUM_VOTERS=1@localhost:9093', '-e', 'KAFKA_LISTENERS=PLAINTEXT://:9092,CONTROLLER://:9093',
            '-e', 'KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://localhost:9092', '-e', 'KAFKA_CONTROLLER_LISTENER_NAMES=CONTROLLER',
            '-e', 'KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT', '-e', 'KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1',
            '-e', 'KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR=1', '-e', 'KAFKA_TRANSACTION_STATE_LOG_MIN_ISR=1', 'apache/kafka:latest')
        Wait-Port 9092 'Kafka'
    }
    if ($localMail -and -not (Test-Port 1025)) {
        Write-Host 'Starting the local mailbox...'
        # Only reachable from this computer: anyone who can read the mailbox can sign in as anybody.
        Start-Container orka-mailpit @('-p', '127.0.0.1:1025:1025', '-p', '127.0.0.1:8025:8025', 'axllent/mailpit:latest')
        Wait-Port 1025 'The mailbox'
    }
    New-Item -ItemType Directory -Force logs | Out-Null
    Write-Host 'Starting the services, about half a minute...'
    # One after the other at first: each of these updates the database tables when it starts.
    Start-OrkaService DefinitionManager; Wait-Port 9090 DefinitionManager
    if ($services -contains 'AuthorizationManager') { Start-OrkaService AuthorizationManager; Wait-Port 6060 AuthorizationManager }
    Start-OrkaService RunManager; Wait-Port 7070 RunManager
    'RestService', 'Automata', 'ScriptExecutor', 'NotificationManager' | ForEach-Object { Start-OrkaService $_ }
    Wait-Port 4536 RestService; Wait-Port 4646 NotificationManager
    Write-Host 'Orka is running. Open http://localhost:8080  (Ctrl+C stops it)' -ForegroundColor Green
    if ($localMail) { Write-Host 'Its emails, sign-in codes included, arrive at http://localhost:8025' }
    $web = Start-Process node -ArgumentList 'node_modules\vite\bin\vite.js' -WorkingDirectory frontend -NoNewWindow -PassThru
    # Looks after the services until the web application ends or Ctrl+C is pressed.
    $restarts = @{}
    while (-not $web.HasExited) {
        Start-Sleep 2
        foreach ($s in @($started)) {
            if (-not $s.Process.HasExited) { continue }
            $started.Remove($s)
            $restarts[$s.Name] = 1 + $restarts[$s.Name]
            Copy-Item "logs\$($s.Name).log" "logs\$($s.Name).previous.log" -Force -ErrorAction SilentlyContinue
            if ($restarts[$s.Name] -gt 5) { Write-Host "$($s.Name) stopped again and stays off. See logs\$($s.Name).previous.log" -ForegroundColor Red; continue }
            Write-Host "$($s.Name) stopped. Starting it again; what it said before is in logs\$($s.Name).previous.log" -ForegroundColor Yellow
            Start-OrkaService $s.Name
        }
    }
}
finally {
    if ($web -and -not $web.HasExited) { Stop-Process -Id $web.Id -Force }
    foreach ($s in $started) { if (-not $s.Process.HasExited) { Stop-Process -Id $s.Process.Id -Force } }
    foreach ($name in $containers) { & docker stop $name | Out-Null }
    Write-Host 'Stopped.'
}
