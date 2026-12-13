param(
    [Parameter(Mandatory)]
    [string] $PythonPath,
    [Parameter(Mandatory)]
    [string] $SettingsPath,
    [switch] $RunTask
)

$ErrorActionPreference = 'Stop'
$taskName = 'Signletter OCI A1 launch'
$launcher = Join-Path $PSScriptRoot 'launch.py'

if ($RunTask) {
    & $PythonPath $launcher $SettingsPath
    $result = $LASTEXITCODE
    Disable-ScheduledTask -TaskName $taskName | Out-Null
    exit $result
}

$PythonPath = (Resolve-Path -LiteralPath $PythonPath).Path
$SettingsPath = (Resolve-Path -LiteralPath $SettingsPath).Path
& $PythonPath $launcher $SettingsPath --check
if ($LASTEXITCODE -ne 0) {
    throw 'OCI preflight failed. The task was not registered.'
}

if (Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue) {
    throw "A task named '$taskName' already exists. Review its state before starting another run."
}

$user = [Security.Principal.WindowsIdentity]::GetCurrent().Name
$powerShell = (Get-Command powershell.exe).Source
$arguments = '-NoProfile -NonInteractive -WindowStyle Hidden -File "{0}" -PythonPath "{1}" -SettingsPath "{2}" -RunTask' -f $PSCommandPath, $PythonPath, $SettingsPath
$action = New-ScheduledTaskAction -Execute $powerShell -Argument $arguments
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $user
$options = New-ScheduledTaskSettingsSet -MultipleInstances IgnoreNew -ExecutionTimeLimit ([TimeSpan]::Zero) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Settings $options -User $user | Out-Null
Start-ScheduledTask -TaskName $taskName
