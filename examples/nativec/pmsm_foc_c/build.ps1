$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$inc = Join-Path $here "..\..\..\backend\gecko-simulation-core\src\main\resources\gecko\nativec"
$src = Join-Path $here "pmsm_foc.c"
$out = Join-Path $here "pmsm_foc.dll"

if (Get-Command gcc -ErrorAction SilentlyContinue) {
    gcc -O2 -shared -std=c99 -I"$inc" "$src" -o "$out" -lm
    Write-Host "Built $out with gcc"
} elseif (Get-Command cl -ErrorAction SilentlyContinue) {
    cl /O2 /LD /I"$inc" "$src" /Fe:"$out"
    Write-Host "Built $out with MSVC cl"
} else {
    throw "No C compiler (gcc or cl) found on PATH."
}
