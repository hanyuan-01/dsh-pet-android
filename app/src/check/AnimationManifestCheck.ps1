param(
    [string]$AssetsRoot = (Join-Path $PSScriptRoot '..\main\assets')
)

$ErrorActionPreference = 'Stop'
$manifestPath = Join-Path $AssetsRoot 'clips.json'
$manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
$clips = @($manifest.clips)
$expected = @{
    random = 89; events = 6; click = 5; move = 3; idle = 1; turn = 1; drag = 1
}

if ($clips.Count -ne 106) { throw "Expected 106 clips; found $($clips.Count)" }
$duplicateIds = @($clips | Group-Object id | Where-Object Count -ne 1)
if ($duplicateIds.Count) { throw "Duplicate clip ids: $($duplicateIds.Name -join ', ')" }

$counts = @{}
$missing = [System.Collections.Generic.List[string]]::new()
$emptyFrames = [System.Collections.Generic.List[string]]::new()
$frameFilesChecked = 0
foreach ($clip in $clips) {
    if (-not $expected.ContainsKey($clip.category)) { throw "Unsupported category '$($clip.category)' for $($clip.id)" }
    if (($clip.id -split '/', 2)[0] -cne $clip.category) { throw "Source folder/category mismatch for $($clip.id): $($clip.category)" }
    $counts[$clip.category] = 1 + [int]$counts[$clip.category]
    $executor = switch ($clip.category) {
        { $_ -in 'random','events' } { 'ACTS'; break }
        'click' { 'CLICK_VISUAL'; break }
        'drag' { 'DRAG_VISUAL'; break }
        'move' { 'MOVE'; break }
        'idle' { 'IDLE'; break }
        'turn' { 'TURN'; break }
    }
    if ([string]::IsNullOrWhiteSpace($executor)) { throw "No executor mapping for $($clip.id)" }
    for ($frame = 1; $frame -le [int]$clip.frames; $frame++) {
        $framePath = Join-Path $AssetsRoot ("anim\{0}\f_{1:D4}.webp" -f $clip.id.Replace('/', '\'), $frame)
        $frameFilesChecked++
        if (-not (Test-Path -LiteralPath $framePath -PathType Leaf)) {
            $missing.Add("$($clip.id)#$frame")
        } elseif ((Get-Item -LiteralPath $framePath).Length -le 0) {
            $emptyFrames.Add("$($clip.id)#$frame")
        }
    }
}
foreach ($category in $expected.Keys) {
    if ([int]$counts[$category] -ne $expected[$category]) {
        throw "Category '$category' expected $($expected[$category]); found $($counts[$category])"
    }
}
if ($missing.Count) { throw "Missing frame resources ($($missing.Count)): $($missing -join ', ')" }
if ($emptyFrames.Count) { throw "Empty resource files ($($emptyFrames.Count)): $($emptyFrames -join ', ')" }

Write-Output ("PASS: {0} unique candidates; categories {1}; {2} frame paths exist and are non-empty (existence only, no decode)" -f $clips.Count, (($expected.Keys | Sort-Object | ForEach-Object { "$_=$($counts[$_])" }) -join ', '), $frameFilesChecked)
