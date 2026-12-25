param(
    [switch]$SkipExamples,
    [string]$BaseUrl = "",
    [int]$ExamplePort = 18085,
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Push-Location $RepoRoot

$ServerProc = $null
try {
    Write-Host "==> [1/4] Backend tests (gecko-simulation-core, gecko-mcp, gecko-rest-api)" -ForegroundColor Cyan
    mvn -f pom.xml test -pl backend/gecko-simulation-core,backend/gecko-mcp,backend/gecko-rest-api -am --no-transfer-progress
    if ($LASTEXITCODE -ne 0) { throw "Backend tests failed (exit $LASTEXITCODE)" }

    Write-Host "==> [2/4] Frontend typecheck + Vitest suite (includes cross-layer contracts)" -ForegroundColor Cyan
    npm --prefix frontend test -- --run
    if ($LASTEXITCODE -ne 0) { throw "Frontend tests failed (exit $LASTEXITCODE)" }

    if (-not $SkipBuild) {
        Write-Host "==> [3/4] Frontend production build + Spring static bundle (build:spring)" -ForegroundColor Cyan
        npm --prefix frontend run build:spring
        if ($LASTEXITCODE -ne 0) { throw "Frontend build:spring failed (exit $LASTEXITCODE)" }
    }

    if (-not $SkipExamples) {
        $TargetUrl = $BaseUrl
        if ([string]::IsNullOrWhiteSpace($TargetUrl)) {
            Write-Host "==> [4/4] Installing core + launching temporary REST server on :$ExamplePort for verify-examples.py" -ForegroundColor Cyan
            mvn -f pom.xml install -pl backend/gecko-simulation-core -DskipTests --no-transfer-progress
            if ($LASTEXITCODE -ne 0) { throw "Core install failed (exit $LASTEXITCODE)" }

            $ServerProc = Start-Process -FilePath "mvn.cmd" `
                -ArgumentList "-f", "pom.xml", "-pl", "backend/gecko-rest-api", "spring-boot:run", "-Dspring-boot.run.arguments=--server.port=$ExamplePort", "--no-transfer-progress" `
                -WorkingDirectory $RepoRoot -PassThru -NoNewWindow
            $TargetUrl = "http://localhost:$ExamplePort"

            $Ready = $false
            for ($i = 0; $i -lt 90; $i++) {
                if ($ServerProc.HasExited) { throw "Temporary REST server exited early (code $($ServerProc.ExitCode))" }
                try {
                    Invoke-RestMethod -Uri "$TargetUrl/gecko/api/v1/circuits/catalog" -TimeoutSec 2 | Out-Null
                    $Ready = $true
                    break
                } catch {
                    Start-Sleep -Milliseconds 500
                }
            }
            if (-not $Ready) { throw "Temporary REST server did not become ready at $TargetUrl within 45s" }
        } else {
            Write-Host "==> [4/4] Running verify-examples.py against $TargetUrl" -ForegroundColor Cyan
        }

        python scripts/verify-examples.py --base-url $TargetUrl
        if ($LASTEXITCODE -ne 0) { throw "Example verification failed (exit $LASTEXITCODE)" }
    }

    Write-Host "`nAll checks PASSED." -ForegroundColor Green
}
finally {
    if ($ServerProc -and -not $ServerProc.HasExited) {
        Stop-Process -Id $ServerProc.Id -Force -ErrorAction SilentlyContinue
        # Ensure child Java process spawned by spring-boot:run is also stopped
        Get-CimInstance Win32_Process -Filter "ParentProcessId = $($ServerProc.Id)" -ErrorAction SilentlyContinue |
            ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    }
    Pop-Location
}
