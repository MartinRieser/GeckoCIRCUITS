<#
.SYNOPSIS
    Strict JDK 25 launcher for the GeckoCIRCUITS standalone headless CLI.
    Preserves the caller's working directory so external benches (e.g. mtb_sim)
    resolve relative paths cleanly without requiring GECKO_HOME.
#>
$ErrorActionPreference = 'Stop'

function Test-IsJdk25 {
    param([string]$JavaExe)
    if (-not $JavaExe -or -not (Test-Path -LiteralPath $JavaExe)) {
        return $false
    }
    $prev = $ErrorActionPreference
    try {
        # PowerShell 5.1 turns native stderr (java -version) into ErrorRecords under 'Stop'.
        $ErrorActionPreference = 'Continue'
        $verOutput = (& $JavaExe -version 2>&1) | ForEach-Object { $_.ToString() } | Out-String
        return ($verOutput -match 'version "25(\.|"|\s|$)')
    } catch {
        return $false
    } finally {
        $ErrorActionPreference = $prev
    }
}

function Resolve-Jdk25Executable {
    $candidates = New-Object System.Collections.Generic.List[string]

    if ($env:GECKO_JDK25_HOME) {
        $candidates.Add((Join-Path $env:GECKO_JDK25_HOME 'bin\java.exe'))
    }
    if ($env:JAVA_HOME) {
        $candidates.Add((Join-Path $env:JAVA_HOME 'bin\java.exe'))
    }
    if ($env:USERPROFILE) {
        $jdksDir = Join-Path $env:USERPROFILE '.jdks'
        if (Test-Path -LiteralPath $jdksDir) {
            Get-ChildItem -LiteralPath $jdksDir -Directory -Filter 'jdk-25*' -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending |
                ForEach-Object { $candidates.Add((Join-Path $_.FullName 'bin\java.exe')) }
        }
    }
    $pathJava = Get-Command java -ErrorAction SilentlyContinue
    if ($pathJava -and $pathJava.Source) {
        $candidates.Add($pathJava.Source)
    }

    foreach ($exe in $candidates) {
        if (Test-IsJdk25 -JavaExe $exe) {
            return $exe
        }
    }
    return $null
}

$javaExe = Resolve-Jdk25Executable
if (-not $javaExe) {
    [Console]::Error.WriteLine('[gecko-cli] ERROR: JDK 25 is required exclusively, but no JDK 25 executable was found.')
    [Console]::Error.WriteLine('[gecko-cli] Set GECKO_JDK25_HOME or JAVA_HOME to your JDK 25 installation (other JDK versions are rejected).')
    exit 2
}

$repoRoot = Split-Path -Parent $PSScriptRoot
$jarPath = Join-Path $repoRoot 'backend\gecko-mcp\target\gecko-mcp.jar'
if (-not (Test-Path -LiteralPath $jarPath)) {
    [Console]::Error.WriteLine("[gecko-cli] ERROR: Packaged JAR not found: $jarPath")
    [Console]::Error.WriteLine('[gecko-cli] Build it with JDK 25: mvn -pl backend/gecko-mcp package')
    exit 2
}

$xmx = if ($env:GECKO_XMX -and $env:GECKO_XMX.Trim()) { $env:GECKO_XMX.Trim() } else { '4g' }
& $javaExe '--enable-native-access=ALL-UNNAMED' "-Xmx$xmx" '-jar' $jarPath @args
exit $LASTEXITCODE
