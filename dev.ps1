<#
.SYNOPSIS
  FurniStore developer commands for Windows. Same targets as the Makefile.

.EXAMPLE
  ./dev.ps1 env                 # create .env with random local secrets (again later: adds new keys only)
  ./dev.ps1 up                  # start the local stack (PostgreSQL, Keycloak, Kafka, Redis, MinIO, Grafana)
  ./dev.ps1 run tenant-service  # run one service against the local stack
  ./dev.ps1 check               # build + unit + integration tests + coverage gate
#>
param(
    [Parameter(Position = 0)] [string] $Target = "help",
    [Parameter(Position = 1)] [string] $Service = ""
)

$ErrorActionPreference = "Stop"
$Root = $PSScriptRoot
$EnvFile = Join-Path $Root ".env"
$ComposeFile = Join-Path $Root "infra\docker-compose\compose.yaml"
$Services = @("api-gateway", "tenant-service", "catalog-service", "inventory-service", "billing-service")
# One-shot MinIO set-up (compose profile "init"), in order: buckets, then catalog-service's own user and policy.
$MinioInitSteps = @("minio-init", "minio-init-catalog-policy", "minio-init-catalog-user", "minio-init-catalog-attach")

# Native tools write progress to stderr. In Windows PowerShell 5.1 that becomes an error record under
# ErrorActionPreference=Stop, so native calls run with Continue and are judged by their exit code.
function Invoke-Gradle {
    $ErrorActionPreference = "Continue"
    & (Join-Path $Root "backend\gradlew.bat") -p (Join-Path $Root "backend") @args
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

function Invoke-Compose {
    if (-not (Test-Path $EnvFile)) { throw ".env not found. Run './dev.ps1 env' first." }
    $ErrorActionPreference = "Continue"
    & docker compose --env-file $EnvFile -f $ComposeFile @args
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

function New-LocalSecret {
    $bytes = New-Object byte[] 24
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    # Prefix guarantees upper case, lower case, digit and symbol for Keycloak's password policy.
    return "Fs9-" + ([Convert]::ToBase64String($bytes) -replace '[+/=]', '')
}

switch ($Target) {
    "help" {
        @"
FurniStore dev commands (./dev.ps1 <target>)
  env        Create .env with random local secrets; on an existing .env only add new keys
  up         Start the local stack in the background
  down       Stop the stack (keeps data)
  reset      Stop the stack and DELETE its volumes (databases, Kafka, MinIO)
  ps         Show stack status
  logs       Follow stack logs (optional: ./dev.ps1 logs keycloak)
  build      Compile and assemble all backend projects (no tests)
  test       Unit tests (no Docker needed)
  check      Unit + Testcontainers integration tests + coverage gate (needs Docker)
  run <svc>  Run one service locally: $($Services -join ', ')
  sbom       Generate the CycloneDX SBOM (backend/build/reports/cyclonedx)
  depcheck   OWASP Dependency-Check (needs an NVD API key; asks for it if NVD_API_KEY is not set)
  clean      Delete backend build outputs
"@
    }
    "env" {
        $utf8 = New-Object Text.UTF8Encoding($false)
        $template = Get-Content (Join-Path $Root ".env.example")
        if (Test-Path $EnvFile) {
            # Never change existing values; only append keys added to .env.example since.
            $existing = @{}
            Get-Content $EnvFile | ForEach-Object { if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=') { $existing[$Matches[1]] = $true } }
            $missing = @($template | Where-Object { $_ -match '^([A-Za-z_][A-Za-z0-9_]*)=' -and -not $existing.ContainsKey($Matches[1]) })
            if ($missing.Count -eq 0) { Write-Host ".env is up to date; nothing changed."; return }
            $added = $missing | ForEach-Object { if ($_ -match '__GENERATE__') { $_.Replace('__GENERATE__', (New-LocalSecret)) } else { $_ } }
            $raw = [IO.File]::ReadAllText($EnvFile)
            if ($raw.Length -gt 0 -and -not $raw.EndsWith("`n")) { [IO.File]::AppendAllText($EnvFile, [Environment]::NewLine, $utf8) }
            [IO.File]::AppendAllLines($EnvFile, [string[]]$added, $utf8)
            Write-Host ("Added to .env: " + (($added | ForEach-Object { $_.Split('=')[0] }) -join ', '))
            return
        }
        $lines = $template | ForEach-Object {
            if ($_ -match '__GENERATE__') { $_.Replace('__GENERATE__', (New-LocalSecret)) } else { $_ }
        }
        [IO.File]::WriteAllLines($EnvFile, [string[]]$lines, $utf8)
        Write-Host "Created .env with random local secrets."
    }
    "up" {
        Invoke-Compose up -d --wait --remove-orphans
        foreach ($step in $MinioInitSteps) { Invoke-Compose run --rm $step }
    }
    "down" { Invoke-Compose down }
    "reset" { Invoke-Compose down --volumes }
    "ps" { Invoke-Compose ps }
    "logs" { if ($Service) { Invoke-Compose logs -f $Service } else { Invoke-Compose logs -f } }
    "build" { Invoke-Gradle assemble }
    "test" { Invoke-Gradle test }
    "check" { Invoke-Gradle check }
    "run" {
        if ($Services -notcontains $Service) { throw "Usage: ./dev.ps1 run <$($Services -join '|')>" }
        Invoke-Gradle ":${Service}:bootRun"
    }
    "sbom" { Invoke-Gradle cyclonedxBom }
    "depcheck" {
        # OWASP Dependency-Check needs an NVD API key. Use NVD_API_KEY from this shell or your Windows
        # user environment; otherwise ask for it (hidden input) and use it for this run only.
        $prompted = $false
        if (-not $env:NVD_API_KEY) { $env:NVD_API_KEY = [Environment]::GetEnvironmentVariable("NVD_API_KEY", "User") }
        if (-not $env:NVD_API_KEY) {
            $secure = Read-Host "NVD API key (hidden; used for this run only)" -AsSecureString
            $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
            try { $env:NVD_API_KEY = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
            finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
            $prompted = $true
        }
        $ErrorActionPreference = "Continue"
        & (Join-Path $Root "backend\gradlew.bat") -p (Join-Path $Root "backend") --console=plain `
            --no-configuration-cache --no-parallel dependencyCheckAggregate
        $code = $LASTEXITCODE
        if ($prompted) { Remove-Item Env:NVD_API_KEY }
        Write-Host "Report: backend\build\reports\dependency-check\dependency-check-report.html (exit code $code)"
        exit $code
    }
    "clean" { Invoke-Gradle clean }
    default { throw "Unknown target '$Target'. Run './dev.ps1 help'." }
}
