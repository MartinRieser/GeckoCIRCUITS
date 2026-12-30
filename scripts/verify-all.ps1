param(
    [switch]$SkipExamples,
    [string]$BaseUrl = "",
    [int]$ExamplePort = 18085,
    [switch]$SkipBuild,
    [switch]$SkipDesktop,
    [switch]$SkipAudit
)

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Push-Location $RepoRoot

$ServerProc = $null
$CreatedEngineDir = $false
$CreatedVersionStub = $false
$JarLocked = $false

function Test-JarLocked([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        return $false
    }
    $Probe = "$Path.locktest"
    try {
        [System.IO.File]::Move($Path, $Probe)
        [System.IO.File]::Move($Probe, $Path)
        return $false
    }
    catch {
        return $true
    }
}

try {
    Write-Host "==> [1/7] Deterministic quality audit (ratchet against baseline)" -ForegroundColor Cyan
    python scripts/quality-audit.py --baseline quality/baseline.json --fail-on medium --output quality/audit-report.json
    if ($LASTEXITCODE -ne 0) { throw "Quality audit failed (exit $LASTEXITCODE)" }

    Write-Host "==> [2/7] Docs nav and relative link check" -ForegroundColor Cyan
    python scripts/check-docs.py --fail-on all
    if ($LASTEXITCODE -ne 0) { throw "Docs check failed (exit $LASTEXITCODE)" }

    Write-Host "==> [3/7] Frontend ESLint" -ForegroundColor Cyan
    npm --prefix frontend run lint
    if ($LASTEXITCODE -ne 0) { throw "Frontend lint failed (exit $LASTEXITCODE)" }

    Write-Host "==> [4/7] Frontend typecheck + Vitest suite + coverage thresholds" -ForegroundColor Cyan
    npm --prefix frontend run test:coverage
    if ($LASTEXITCODE -ne 0) { throw "Frontend test:coverage failed (exit $LASTEXITCODE)" }

    if (-not $SkipAudit) {
        Write-Host "    Running npm audit --audit-level=high" -ForegroundColor Gray
        $AuditOut = (& npm --prefix frontend audit --audit-level=high 2>&1 | Out-String)
        $AuditExit = $LASTEXITCODE
        if ($AuditExit -ne 0) {
            if ($AuditOut -match '(?i)ENOTFOUND|EAI_AGAIN|ECONNREFUSED|ETIMEDOUT|ECONNRESET|fetch failed|network') {
                Write-Host "    [WARN] npm audit unreachable (offline/registry error); continuing." -ForegroundColor Yellow
            }
            else {
                Write-Host $AuditOut
                throw "Frontend npm audit failed (exit $AuditExit)"
            }
        }
    }

    if (-not $SkipBuild) {
        Write-Host "==> [5/7] Frontend production build + Spring static bundle (build:spring)" -ForegroundColor Cyan
        npm --prefix frontend run build:spring
        if ($LASTEXITCODE -ne 0) { throw "Frontend build:spring failed (exit $LASTEXITCODE)" }
    }
    else {
        Write-Host "==> [5/7] Frontend build skipped (-SkipBuild)" -ForegroundColor Yellow
    }

    Write-Host "==> [6/7] Backend verification (core, mcp, rest-api + JaCoCo + Failsafe ITs)" -ForegroundColor Cyan
    $RestJarPath = Join-Path $RepoRoot "backend\gecko-rest-api\target\gecko-rest-api.jar"
    $JarLocked = Test-JarLocked $RestJarPath
    if (-not $JarLocked) {
        mvn -f pom.xml verify -pl backend/gecko-simulation-core,backend/gecko-mcp,backend/gecko-rest-api -am --no-transfer-progress
        if ($LASTEXITCODE -ne 0) { throw "Backend verify failed (exit $LASTEXITCODE)" }
    }
    else {
        Write-Host "    [WARN] gecko-rest-api.jar is locked by a running local server; verifying core+mcp and running rest-api tests + JaCoCo check without repackaging." -ForegroundColor Yellow
        mvn -f pom.xml verify -pl backend/gecko-simulation-core,backend/gecko-mcp -am --no-transfer-progress
        if ($LASTEXITCODE -ne 0) { throw "Backend core/mcp verify failed (exit $LASTEXITCODE)" }

        mvn -f pom.xml install -pl backend/gecko-simulation-core -DskipTests "-Djacoco.skip=true" --no-transfer-progress
        if ($LASTEXITCODE -ne 0) { throw "Core install failed (exit $LASTEXITCODE)" }

        mvn -f pom.xml test "jacoco:report@report" "jacoco:check@check" -pl backend/gecko-rest-api --no-transfer-progress
        if ($LASTEXITCODE -ne 0) { throw "Backend rest-api test/JaCoCo check failed (exit $LASTEXITCODE)" }
    }

    if (-not $SkipExamples) {
        $TargetUrl = $BaseUrl
        if ([string]::IsNullOrWhiteSpace($TargetUrl)) {
            if (-not $JarLocked -and (Test-Path -LiteralPath $RestJarPath -PathType Leaf)) {
                Write-Host "    Launching temporary REST JAR on :$ExamplePort for verify-examples.py" -ForegroundColor Gray
                $ServerProc = Start-Process -FilePath "java" `
                    -ArgumentList "-jar", $RestJarPath, "--server.port=$ExamplePort" `
                    -WorkingDirectory $RepoRoot -PassThru -NoNewWindow
            }
            else {
                Write-Host "    Installing core + launching temporary REST server (spring-boot:run) on :$ExamplePort for verify-examples.py" -ForegroundColor Gray
                mvn -f pom.xml install -pl backend/gecko-simulation-core -DskipTests "-Djacoco.skip=true" --no-transfer-progress
                if ($LASTEXITCODE -ne 0) { throw "Core install failed (exit $LASTEXITCODE)" }

                $ServerProc = Start-Process -FilePath "mvn.cmd" `
                    -ArgumentList "-f", "pom.xml", "-pl", "backend/gecko-rest-api", "spring-boot:run", "-Dspring-boot.run.arguments=--server.port=$ExamplePort", "--no-transfer-progress" `
                    -WorkingDirectory $RepoRoot -PassThru -NoNewWindow
            }
            $TargetUrl = "http://127.0.0.1:$ExamplePort"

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
            Write-Host "    Running verify-examples.py against $TargetUrl" -ForegroundColor Gray
        }

        python scripts/verify-examples.py --base-url $TargetUrl
        if ($LASTEXITCODE -ne 0) { throw "Example verification failed (exit $LASTEXITCODE)" }
    }
    else {
        Write-Host "    Example verification skipped (-SkipExamples)" -ForegroundColor Yellow
    }

    if (-not $SkipDesktop) {
        $CargoCmd = Get-Command cargo -ErrorAction SilentlyContinue
        if ($null -eq $CargoCmd) {
            Write-Host "==> [7/7] Desktop Rust checks skipped (cargo not found on PATH)" -ForegroundColor Yellow
        }
        else {
            Write-Host "==> [7/7] Desktop Rust checks (fmt, clippy, test, check)" -ForegroundColor Cyan
            $EngineDir = Join-Path $RepoRoot "desktop\app\engine"
            $VersionStub = Join-Path $EngineDir "VERSION"
            if (-not (Test-Path -LiteralPath $EngineDir)) {
                New-Item -ItemType Directory -Path $EngineDir -Force | Out-Null
                $CreatedEngineDir = $true
                Set-Content -LiteralPath $VersionStub -Value "compile-check-stub" -Encoding ASCII
                $CreatedVersionStub = $true
            }
            Push-Location (Join-Path $RepoRoot "desktop")
            try {
                cargo fmt --check
                if ($LASTEXITCODE -ne 0) { throw "cargo fmt --check failed (exit $LASTEXITCODE)" }

                cargo clippy --workspace -- -D warnings
                if ($LASTEXITCODE -ne 0) { throw "cargo clippy failed (exit $LASTEXITCODE)" }

                cargo test -p gecko-engine
                if ($LASTEXITCODE -ne 0) { throw "cargo test -p gecko-engine failed (exit $LASTEXITCODE)" }

                cargo check -p gecko-desktop
                if ($LASTEXITCODE -ne 0) { throw "cargo check -p gecko-desktop failed (exit $LASTEXITCODE)" }
            }
            finally {
                Pop-Location
            }
        }
    }
    else {
        Write-Host "==> [7/7] Desktop Rust checks skipped (-SkipDesktop)" -ForegroundColor Yellow
    }

    Write-Host "`nAll checks PASSED." -ForegroundColor Green
}
finally {
    if ($ServerProc -and -not $ServerProc.HasExited) {
        & taskkill /PID $ServerProc.Id /T /F 2>$null | Out-Null
    }
    if ($CreatedVersionStub -and (Test-Path -LiteralPath $VersionStub)) {
        Remove-Item -LiteralPath $VersionStub -Force -ErrorAction SilentlyContinue
    }
    if ($CreatedEngineDir -and (Test-Path -LiteralPath $EngineDir)) {
        Remove-Item -LiteralPath $EngineDir -Recurse -Force -ErrorAction SilentlyContinue
    }
    Pop-Location
}
