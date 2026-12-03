# Compile an isolated copy with the nullable-price fallback removed.
# A failure is expected; the actual project sources are never changed.
$ErrorActionPreference = 'Stop'
$taskProjectRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$taskProbeRoot = Join-Path $taskProjectRoot ('build\null-safety-probe-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $taskProbeRoot -Force | Out-Null
foreach ($taskName in @('build.gradle.kts', 'settings.gradle.kts', 'gradle')) {
    Copy-Item -LiteralPath (Join-Path $taskProjectRoot $taskName) -Destination $taskProbeRoot -Recurse
}
New-Item -ItemType Directory -Path (Join-Path $taskProbeRoot 'src') | Out-Null
Copy-Item -LiteralPath (Join-Path $taskProjectRoot 'src\main') -Destination (Join-Path $taskProbeRoot 'src') -Recurse
$taskSource = Join-Path $taskProbeRoot 'src\main\kotlin\ua\kpi\comsys\polyglot\kotlin\ProductCatalogOptimizer.kt'
$taskOriginal = [IO.File]::ReadAllText($taskSource)
$taskNeedle = 'runInterruptible { repository.findBasePrice(id) } ?: defaultPrice'
if (-not $taskOriginal.Contains($taskNeedle)) {
    throw 'The expected null fallback was not found; update the probe before running it.'
}
[IO.File]::WriteAllText($taskSource, $taskOriginal.Replace($taskNeedle, 'runInterruptible { repository.findBasePrice(id) }'), [Text.UTF8Encoding]::new($false))

$taskPreviousPreference = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    $taskWrapperJar = Join-Path $taskProbeRoot 'gradle\wrapper\gradle-wrapper.jar'
    $taskLog = @(& java -classpath $taskWrapperJar org.gradle.wrapper.GradleWrapperMain -p $taskProbeRoot compileKotlin --console=plain 2>&1 | ForEach-Object { $_.ToString() })
    $taskExit = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $taskPreviousPreference
}
$taskLogText = $taskLog -join [Environment]::NewLine
$taskExpectedDiagnostic = $taskLogText -match '(?i)(type mismatch|initializer type mismatch|return type mismatch|argument type mismatch)'
$taskPassed = ($taskExit -ne 0) -and $taskExpectedDiagnostic -and ($taskLogText -match 'BigDecimal\?')
$taskHeader = @(
    'Null-safety negative compilation check',
    'Mutation: removed ?: defaultPrice from the isolated Kotlin service copy.',
    ('Compiler exit code: ' + $taskExit),
    ('Expected nullable/non-null type mismatch detected: ' + $taskPassed),
    'Original project source files were preserved.',
    ''
)
$taskResults = Join-Path $taskProjectRoot 'results'
New-Item -ItemType Directory -Path $taskResults -Force | Out-Null
($taskHeader + $taskLog) | Set-Content -LiteralPath (Join-Path $taskResults 'null-safety-check.txt') -Encoding utf8
$taskHeader
if (-not $taskPassed) { throw 'Null-safety probe did not fail with the expected nullable BigDecimal type mismatch.' }
