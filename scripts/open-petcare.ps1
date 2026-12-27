param([switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$route = '/api/v1/webhooks/sepay'
$policy = Join-Path $PWD 'infrastructure\ngrok-sepay.yml'
if (!(Test-Path -LiteralPath $policy -PathType Leaf)) {
    # Restore the webhook-only policy if the local file was discarded.
    $rules = @"
on_http_request:
  - expressions:
      - "req.url.path != '$route' || req.method != 'POST'"
    actions:
      - type: custom-response
        config:
          status_code: 404
          body: "Not found"
"@
    New-Item -ItemType File -Path $policy -Value $rules | Out-Null
}
$local = 'http://127.0.0.1:8000'

function Test-DockerReady {
    $ErrorActionPreference = 'Continue'
    & docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
    return $LASTEXITCODE -eq 0
}

function Test-WebhookGuard([string]$url) {
    $status = & curl.exe -s -o NUL -w '%{http_code}' --max-time 8 -X POST -H 'Content-Type: application/json' -d '{}' $url
    return $status -eq '401'
}

function Get-TunnelUrl([string]$line) {
    try { $entry = $line | ConvertFrom-Json } catch { return }
    if ($entry.msg -eq 'started tunnel' -and $entry.url -match '^https://[a-zA-Z0-9.-]+/?$') {
        return $entry.url.TrimEnd('/')
    }
}

function Test-WebhookChanged([string]$path, [string]$url) {
    return !(Test-Path -LiteralPath $path) -or ([string](Get-Content -LiteralPath $path -Raw)).Trim() -ne $url
}

Write-Host '1/3  Kiem tra Docker Desktop...'
if (!(Test-DockerReady)) {
    Start-Process "$env:ProgramFiles\Docker\Docker\Docker Desktop.exe" -WindowStyle Hidden
    $until = (Get-Date).AddMinutes(3)
    while (!(Test-DockerReady)) {
        if ((Get-Date) -gt $until) { throw 'Docker Desktop chua san sang.' }
        Start-Sleep 3
    }
}
Write-Host '2/3  Chuan bi PetCare...'
$required = @(docker compose config --services)
if ($LASTEXITCODE -ne 0 -or !$required.Count) { throw 'Kiem tra .env va Docker Compose.' }
$ready = @(docker compose ps --format '{{.Service}} {{.State}} {{.Health}}' | ForEach-Object {
    if ($_ -match '^(\S+) running\s*(healthy)?$') { $Matches[1] }
})
if ($required | Where-Object { $_ -notin $ready }) {
    docker compose up -d --no-recreate --wait --wait-timeout 240
    if ($LASTEXITCODE -ne 0) { throw 'PetCare chua khoi dong du cac dich vu.' }
}
foreach ($url in @('http://localhost:3000/', "$local/api/v1/services")) {
    & curl.exe -fsS --retry 5 --retry-connrefused --max-time 10 -o NUL $url
    if ($LASTEXITCODE -ne 0) { throw "Khong truy cap duoc $url" }
}
if (!(Test-WebhookGuard "$local$route")) { throw 'Kiem tra lai webhook SePay tai may.' }
if (!$CheckOnly) { Start-Process 'http://localhost:3000/dashboard?tab=ai-chat' }
Write-Host '3/3  Kiem tra ngrok va SePay...'
$key = docker compose exec -T payment-service printenv SEPAY_API_KEY
if (!$key -or $key -eq 'sepay_local_dev_key') { throw 'Can dat SEPAY_API_KEY rieng truoc khi mo webhook.' }
Remove-Variable key
& ngrok config check
if ($LASTEXITCODE -ne 0) { throw 'Kiem tra cau hinh ngrok.' }
if ($CheckOnly) { Write-Host 'Local OK. Chua mo ket noi cong khai.'; return }
if (Get-Process ngrok -ErrorAction SilentlyContinue) {
    throw 'Ngrok dang chay. Dung cua so demo da mo hoac tat ngrok cu roi thu lai.'
}
$dir = Join-Path $env:LOCALAPPDATA 'PetCareDemo'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$lastUrl = Join-Path $dir 'last-webhook.txt'
$log = Join-Path $dir "ngrok-$PID.log"
$tunnel = Start-Process ngrok.exe -ArgumentList @('http','127.0.0.1:8000',"--traffic-policy-file=`"$policy`"",'--inspect=false','--log-format=json',"--log=`"$log`"") -WindowStyle Hidden -PassThru
try {
    $public = $null
    for ($attempt = 0; $attempt -lt 45; $attempt++) {
        Start-Sleep 1
        if ($tunnel.HasExited) { break }
        if (Test-Path $log) {
            foreach ($line in Get-Content -LiteralPath $log -Tail 30) {
                $candidate = Get-TunnelUrl $line
                if ($candidate) { $public = $candidate }
            }
        }
        if (!$public) {
            try {
                $active = Invoke-RestMethod 'http://127.0.0.1:4040/api/tunnels' -TimeoutSec 2
                foreach ($endpoint in $active.tunnels) {
                    if ($endpoint.config.addr -eq 'http://127.0.0.1:8000' -and $endpoint.public_url -match '^https://[a-zA-Z0-9.-]+/?$') {
                        $public = $endpoint.public_url.TrimEnd('/')
                    }
                }
            } catch { continue }
        }
        if ($public) { break }
    }
    if (!$public) { throw "Chua nhan duoc dia chi ngrok. Xem $log" }
    $webhook = "$public$route"
    if (!(Test-WebhookGuard $webhook)) { throw "Khong xac minh duoc duong dan $webhook" }
    if (Test-WebhookChanged $lastUrl $webhook) {
        Write-Host 'Lan dau hoac URL da doi. Doi chieu URL tai https://my.sepay.vn/webhooks' -ForegroundColor Yellow
        Set-Content -LiteralPath $lastUrl -Value $webhook
    }
    Write-Host "Webhook: $webhook" -ForegroundColor Green
    Write-Host 'Giu cua so nay khi demo. Nhan Enter de tat ngrok, giu PetCare chay.'
    while (!$tunnel.HasExited) {
        if ([Console]::KeyAvailable -and [Console]::ReadKey($true).Key -eq 'Enter') { return }
        Start-Sleep -Milliseconds 300
    }
    throw "Ngrok da dung. Xem $log"
} finally {
    if (!$tunnel.HasExited) { $tunnel.Kill() }
}
