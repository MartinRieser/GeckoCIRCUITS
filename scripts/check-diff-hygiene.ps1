param(
    [switch]$SkipEslint,
    [switch]$SkipQualityAudit,
    [switch]$SkipDocsCheck
)

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Push-Location $RepoRoot

$Failures = New-Object System.Collections.Generic.List[string]
$Warnings = New-Object System.Collections.Generic.List[string]

try {
    # Collect staged, unstaged, and untracked files (deduplicated)
    $Unstaged = @(git diff --name-only --diff-filter=ACMRT)
    if ($LASTEXITCODE -ne 0) { throw "git diff --name-only failed (exit $LASTEXITCODE)" }

    $Staged = @(git diff --cached --name-only --diff-filter=ACMRT)
    if ($LASTEXITCODE -ne 0) { throw "git diff --cached --name-only failed (exit $LASTEXITCODE)" }

    $Untracked = @(git ls-files --others --exclude-standard)
    if ($LASTEXITCODE -ne 0) { throw "git ls-files failed (exit $LASTEXITCODE)" }

    $ChangedFiles = @($Unstaged + $Staged + $Untracked | Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | Sort-Object -Unique)

    if ($ChangedFiles.Count -eq 0) {
        Write-Host "No changed or untracked files to inspect." -ForegroundColor Green
        exit 0
    }

    Write-Host "==> Checking $($ChangedFiles.Count) changed/untracked file(s)..." -ForegroundColor Cyan

    # 1. UTF-8 BOM check on source files
    Write-Host "==> [1/6] UTF-8 BOM check (.java, .ts, .tsx, .c, .cpp, .h, .hpp)" -ForegroundColor Cyan
    $BomExtensions = @(".java", ".ts", ".tsx", ".c", ".cpp", ".h", ".hpp")
    $BomCount = 0
    foreach ($RelPath in $ChangedFiles) {
        $Ext = [System.IO.Path]::GetExtension($RelPath).ToLowerInvariant()
        if ($BomExtensions -notcontains $Ext) { continue }
        $FullPath = Join-Path $RepoRoot $RelPath
        if (-not (Test-Path -LiteralPath $FullPath -PathType Leaf)) { continue }

        $Stream = [System.IO.File]::OpenRead($FullPath)
        try {
            if ($Stream.Length -ge 3) {
                $Buf = New-Object byte[] 3
                $Read = $Stream.Read($Buf, 0, 3)
                if ($Read -eq 3 -and $Buf[0] -eq 0xEF -and $Buf[1] -eq 0xBB -and $Buf[2] -eq 0xBF) {
                    $BomCount++
                    $Msg = "UTF-8 BOM detected: $RelPath"
                    $Failures.Add($Msg)
                    Write-Host "  [FAIL] $Msg" -ForegroundColor Red
                }
            }
        }
        finally {
            $Stream.Dispose()
        }
    }
    if ($BomCount -eq 0) {
        Write-Host "  [OK] No UTF-8 BOMs found." -ForegroundColor Green
    }

    # 2. Unused private static final constants in modified .java files
    Write-Host "==> [2/6] Unused private static final constant check (.java)" -ForegroundColor Cyan
    $DeadConstCount = 0
    $ConstDeclRegex = [regex]'private\s+static\s+final\s+[^;=]+?\s+([A-Za-z_][A-Za-z0-9_]*)\s*='
    foreach ($RelPath in $ChangedFiles) {
        if (-not $RelPath.ToLowerInvariant().EndsWith(".java")) { continue }
        $FullPath = Join-Path $RepoRoot $RelPath
        if (-not (Test-Path -LiteralPath $FullPath -PathType Leaf)) { continue }

        $Content = [System.IO.File]::ReadAllText($FullPath)
        $Matches = $ConstDeclRegex.Matches($Content)
        foreach ($Match in $Matches) {
            $Name = $Match.Groups[1].Value
            if ($Name -eq "serialVersionUID") { continue }
            $UseMatches = [regex]::Matches($Content, "\b$([regex]::Escape($Name))\b")
            if ($UseMatches.Count -le 1) {
                $DeadConstCount++
                $Msg = "Unused private static final constant '$Name' in $RelPath"
                $Failures.Add($Msg)
                Write-Host "  [FAIL] $Msg" -ForegroundColor Red
            }
        }
    }
    if ($DeadConstCount -eq 0) {
        Write-Host "  [OK] No unused private static final constants found." -ForegroundColor Green
    }

    # 3. ESLint on modified frontend/{src,test}/*.ts(x) files
    Write-Host "==> [3/6] ESLint check on changed frontend/{src,test}/*.ts(x) files" -ForegroundColor Cyan
    $FrontendFiles = @(
        $ChangedFiles |
            Where-Object {
                $Norm = $_ -replace "\\", "/"
                $Norm -match '^frontend/(src|test)/.*\.tsx?$'
            } |
            Where-Object {
                Test-Path -LiteralPath (Join-Path $RepoRoot $_) -PathType Leaf
            } |
            ForEach-Object {
                ($_ -replace "\\", "/") -replace '^frontend/', ''
            }
    )

    if ($SkipEslint) {
        Write-Host "  [SKIP] ESLint skipped via -SkipEslint." -ForegroundColor Yellow
    }
    elseif ($FrontendFiles.Count -eq 0) {
        Write-Host "  [OK] No changed frontend/{src,test}/*.ts(x) files." -ForegroundColor Green
    }
    else {
        Write-Host "  Running (in frontend/): npx eslint $($FrontendFiles -join ' ')" -ForegroundColor Gray
        Push-Location (Join-Path $RepoRoot "frontend")
        try {
            & npx eslint @FrontendFiles
            $EslintExit = $LASTEXITCODE
        }
        finally {
            Pop-Location
        }
        if ($EslintExit -ne 0) {
            $Msg = "ESLint reported issues on changed frontend/{src,test}/*.ts(x) files (exit $EslintExit)."
            $Failures.Add($Msg)
            Write-Host "  [FAIL] $Msg" -ForegroundColor Red
        }
        else {
            Write-Host "  [OK] ESLint passed with 0 errors." -ForegroundColor Green
        }
    }

    # 4. Detect added enum constants in *Status* enums in git diff
    Write-Host "==> [4/6] *Status* enum addition check (git diff)" -ForegroundColor Cyan
    $StatusAdditions = New-Object System.Collections.Generic.List[string]
    foreach ($DiffCmd in @(@("diff", "-U3"), @("diff", "--cached", "-U3"))) {
        $Lines = @(& git @DiffCmd -- "*.java")
        if ($LASTEXITCODE -ne 0) { continue }

        $CurrentFile = ""
        $InStatusEnum = $false
        $RemovedTokens = @{}
        $AddedTokens = @{}
        foreach ($Line in $Lines) {
            if ($Line -match '^diff --git a/.+ b/(.+)$') {
                if ($CurrentFile -ne "" -and $AddedTokens.ContainsKey($CurrentFile)) {
                    $Rem = if ($RemovedTokens.ContainsKey($CurrentFile)) { $RemovedTokens[$CurrentFile] } else { New-Object System.Collections.Generic.HashSet[string] }
                    foreach ($Tok in $AddedTokens[$CurrentFile]) {
                        if (-not $Rem.Contains($Tok)) {
                            $Entry = "$CurrentFile -> $Tok"
                            if (-not $StatusAdditions.Contains($Entry)) {
                                $StatusAdditions.Add($Entry)
                            }
                        }
                    }
                }
                $CurrentFile = $Matches[1]
                $InStatusEnum = ($CurrentFile -match 'Status')
                continue
            }
            if ($Line -match '^@@') {
                if ($Line -match 'enum\s+\w*Status\w*') {
                    $InStatusEnum = $true
                }
                continue
            }
            if ($Line -match '^[ +]\s*(public\s+)?enum\s+\w*Status\w*') {
                $InStatusEnum = $true
                continue
            }
            if ($InStatusEnum -and $Line -match '^-([^-].*)$') {
                $Body = $Matches[1]
                if (-not $RemovedTokens.ContainsKey($CurrentFile)) {
                    $RemovedTokens[$CurrentFile] = New-Object System.Collections.Generic.HashSet[string]
                }
                foreach ($M in [regex]::Matches($Body, '\b[A-Z][A-Z0-9_]{2,}\b')) {
                    [void]$RemovedTokens[$CurrentFile].Add($M.Value)
                }
            }
            elseif ($InStatusEnum -and $Line -match '^\+([^+].*)$') {
                $Body = $Matches[1]
                if (-not $AddedTokens.ContainsKey($CurrentFile)) {
                    $AddedTokens[$CurrentFile] = New-Object System.Collections.Generic.HashSet[string]
                }
                foreach ($M in [regex]::Matches($Body, '\b[A-Z][A-Z0-9_]{2,}\b')) {
                    [void]$AddedTokens[$CurrentFile].Add($M.Value)
                }
            }
        }
        if ($CurrentFile -ne "" -and $AddedTokens.ContainsKey($CurrentFile)) {
            $Rem = if ($RemovedTokens.ContainsKey($CurrentFile)) { $RemovedTokens[$CurrentFile] } else { New-Object System.Collections.Generic.HashSet[string] }
            foreach ($Tok in $AddedTokens[$CurrentFile]) {
                if (-not $Rem.Contains($Tok)) {
                    $Entry = "$CurrentFile -> $Tok"
                    if (-not $StatusAdditions.Contains($Entry)) {
                        $StatusAdditions.Add($Entry)
                    }
                }
            }
        }
    }

    if ($StatusAdditions.Count -gt 0) {
        Write-Host "  [WARN] Added *Status* enum constant(s) detected:" -ForegroundColor Yellow
        foreach ($Item in $StatusAdditions) {
            Write-Host "         - $Item" -ForegroundColor Yellow
            $Warnings.Add("New status enum constant: $Item")
        }
        Write-Host ""
        Write-Host "  Sibling-grep checklist (verify ALL transports & endpoints handle the new state):" -ForegroundColor Yellow
        Write-Host "    [ ] REST controllers (GET / POST / DELETE / export)" -ForegroundColor Yellow
        Write-Host "    [ ] SSE listeners / event emitters" -ForegroundColor Yellow
        Write-Host "    [ ] WebSocket / STOMP broadcasts" -ForegroundColor Yellow
        Write-Host "    [ ] MCP tools & GeckoTools.java docstrings" -ForegroundColor Yellow
        Write-Host "    [ ] Frontend hooks, state machines & UI components" -ForegroundColor Yellow
    }
    else {
        Write-Host "  [OK] No new *Status* enum constants added in diff." -ForegroundColor Green
    }

    # 5. Deterministic quality audit (ratchet against baseline)
    Write-Host "==> [5/6] Deterministic quality audit (quality-audit.py --fail-on medium)" -ForegroundColor Cyan
    if ($SkipQualityAudit) {
        Write-Host "  [SKIP] Quality audit skipped via -SkipQualityAudit." -ForegroundColor Yellow
    }
    else {
        & python scripts/quality-audit.py --baseline quality/baseline.json --fail-on medium --output quality/audit-report.json
        if ($LASTEXITCODE -ne 0) {
            $Msg = "quality-audit.py reported new medium+ findings (exit $LASTEXITCODE)."
            $Failures.Add($Msg)
            Write-Host "  [FAIL] $Msg" -ForegroundColor Red
        }
        else {
            Write-Host "  [OK] Quality audit passed with 0 new medium+ findings." -ForegroundColor Green
        }
    }

    # 6. Conditional docs link check and desktop rustfmt check
    Write-Host "==> [6/6] Conditional docs & Rust format checks" -ForegroundColor Cyan
    $DocFiles = @(
        $ChangedFiles | Where-Object {
            $Norm = $_ -replace "\\", "/"
            $Norm -match '^docs/' -or $Norm -eq 'mkdocs.yml'
        }
    )
    if ($SkipDocsCheck) {
        Write-Host "  [SKIP] Docs check skipped via -SkipDocsCheck." -ForegroundColor Yellow
    }
    elseif ($DocFiles.Count -gt 0) {
        & python scripts/check-docs.py --fail-on all
        if ($LASTEXITCODE -ne 0) {
            $Msg = "check-docs.py reported issues (exit $LASTEXITCODE)."
            $Failures.Add($Msg)
            Write-Host "  [FAIL] $Msg" -ForegroundColor Red
        }
        else {
            Write-Host "  [OK] Docs check passed." -ForegroundColor Green
        }
    }
    else {
        Write-Host "  [OK] No changed docs/ or mkdocs.yml files." -ForegroundColor Green
    }

    $RustFiles = @(
        $ChangedFiles | Where-Object {
            $Norm = $_ -replace "\\", "/"
            $Norm -match '^desktop/.*\.rs$'
        }
    )
    if ($RustFiles.Count -gt 0) {
        $CargoCmd = Get-Command cargo -ErrorAction SilentlyContinue
        if ($null -eq $CargoCmd) {
            $Warnings.Add("cargo not found on PATH; skipped rustfmt check for changed desktop/*.rs files.")
            Write-Host "  [WARN] cargo not found on PATH; skipped rustfmt check." -ForegroundColor Yellow
        }
        else {
            Push-Location (Join-Path $RepoRoot "desktop")
            try {
                & cargo fmt --check
                $FmtExit = $LASTEXITCODE
            }
            finally {
                Pop-Location
            }
            if ($FmtExit -ne 0) {
                $Msg = "cargo fmt --check failed in desktop/ (exit $FmtExit). Run 'cargo fmt' in desktop/."
                $Failures.Add($Msg)
                Write-Host "  [FAIL] $Msg" -ForegroundColor Red
            }
            else {
                Write-Host "  [OK] Rust formatting check passed." -ForegroundColor Green
            }
        }
    }
    else {
        Write-Host "  [OK] No changed desktop/*.rs files." -ForegroundColor Green
    }

    Write-Host ""
    if ($Failures.Count -gt 0) {
        Write-Host "Diff hygiene FAILED with $($Failures.Count) error(s):" -ForegroundColor Red
        foreach ($Fail in $Failures) {
            Write-Host "  - $Fail" -ForegroundColor Red
        }
        exit 1
    }

    Write-Host "Diff hygiene PASSED ($($Warnings.Count) warning(s))." -ForegroundColor Green
    exit 0
}
finally {
    Pop-Location
}
