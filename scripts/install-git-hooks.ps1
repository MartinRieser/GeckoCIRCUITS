$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Push-Location $RepoRoot
try {
    git config core.hooksPath .githooks
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to set git config core.hooksPath (exit $LASTEXITCODE)"
    }
    $Configured = git config --get core.hooksPath
    Write-Host "Git hooks installed: core.hooksPath = $Configured" -ForegroundColor Green
    Write-Host "Local CI checks will now run automatically before 'git push'."
    Write-Host "Emergency bypass: `$env:GECKO_SKIP_PRE_PUSH=1; git push  (or git push --no-verify)" -ForegroundColor Gray
}
finally {
    Pop-Location
}
