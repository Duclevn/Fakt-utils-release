# Drive the Fakt-utils desktop through its main flows with Windows UI Automation. Used two ways:
#  - tools\native-desktop\regenerate-ui-metadata.cmd starts the JVM desktop under the GraalVM tracing
#    agent and runs these flows so the agent records what the window touches (-Graceful: the JVM
#    must exit normally for the agent to write its files);
#  - the smoke of a built native desktop: -ExePath ...\Fakt-utils.exe.
# The flows: open UBL XML, CII XML and a Factur-X PDF; XML editor typing and find; the Overview card
# and the Document card (the XML's own rendering, the PDF preview and the Original PDF / XML /
# Visualize from XML tabs; the Seller and Buyer "Peppol lookup" buttons); validate
# all three (Validate split button, then the Validation drawer); UBL to CII, CII to UBL, To Factur-X / ZUGFeRD PDF and To ZUGFeRD XRECHNUNG PDF from the Convert menu;
# strict XML save (blocked, Cancel, Save anyway); Save as; strict PDF save (blocked, Cancel,
# Save anyway, reopen and validate); no staging files left behind; a Factur-X PDF whose page embeds
# raster images (RGB, JPEG, CMYK, ICC) must finish its preview within 30 seconds; a validation
# finding shows its technical details; Copy finding and Copy report fill the clipboard (with the rule
# id); France CTC lists its releases under Rule set; the About dialog opens, lists its dependencies and closes; Tools > Peppol code lists searches,
# follows a process link, shows the one scheme (0246) whose text needs DirectWrite's script analysis, and closes; the command palette (Ctrl+Shift+P) lists commands and opens a code; Tools > Save anonymized copy writes anonymized XML (UBL) and an
# anonymized Factur-X PDF; a finding about a missing element
# (BT-27) names it in its table row and selecting the row opens the finding card under its ghost line; the window writes no exception to its
# standard error. First of all, New test invoice (beta) on the start screen saves a Factur-X PDF and a Belgian XML, which open and pass.
# The 1.9.0 window has a document row (the file as a tab named after it, then one tab per generated
# output, named "Converted UBL, unsaved" and the like, with a "Close <title>" button), under which are
# the Overview card and the Document card, whose tabs are the buttons Original PDF (Factur-X only),
# XML (named "XML, unsaved changes" while the XML has edits) and Visualize from XML. It has no sidebar:
# file and app commands are items of the top bar's File and Tools menus
# (Open, New test invoice (beta), Save changes, Save as, Close invoice, Exit; Command palette, Peppol lookup, Peppol code lists, Save anonymized
# copy; Check for updates, About Fakt-utils),
# Validate is a split button named "Validate with <rule set>", Convert is a menu button, and the
# Validation screen lives in a drawer that a run opens (and "Show validation" reopens). Menu items sit in popup windows
# of the app process, which Get-Roots covers.
# Offline, the Peppol search field in the top bar and the separately named panel field shows
# the Directory filters and the Search button for a name and Look up for a participant ID, sending nothing.
# With UI_FLOWS_NETWORK=1 it also runs About > Check for updates, looks up the Peppol participant 0225:152857363 (live network
# access), selects the Test environment, opens the document types and expands one, searches the
# Peppol Directory for a name (the results say they come from the Directory; Show 20 more; a copy button
# copies the participant ID and says Copied; a result
# opens its live lookup with a link back), and presses the "Peppol lookup" button of a party of the
# sample invoice; without the variable those flows are skipped and the smoke stays offline.
#
#   ui-flows.ps1 -ExePath <exe> [-ExeArgumentsFile <file with the command line>] -Fixtures <dir>
#                -SampleUbl <xml> -WorkRoot <dir> [-Tag smoke] [-Graceful]
# <Fixtures> holds smoke-cii.xml, smoke-facturx.pdf and smoke-facturx-images.pdf
# (tools\native-desktop\MakeFixtures.java).
# Run it in Windows PowerShell 5.1 or PowerShell 7 on an interactive desktop; it clicks the screen.
# Before every click it checks that the window under the pointer belongs to the app process, and before
# every keystroke that the foreground window does; otherwise the step fails instead of hitting another window.
param(
    [Parameter(Mandatory = $true)][string]$ExePath,
    [string]$ExeArgumentsFile = '',
    [Parameter(Mandatory = $true)][string]$Fixtures,
    [Parameter(Mandatory = $true)][string]$SampleUbl,
    [Parameter(Mandatory = $true)][string]$WorkRoot,
    [string]$Tag = 'smoke',
    [switch]$Graceful
)
Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes, System.Windows.Forms, System.Drawing
$ErrorActionPreference = 'Stop'
$script:AE = [System.Windows.Automation.AutomationElement]
$script:TS = [System.Windows.Automation.TreeScope]
$script:Exe = (Resolve-Path -LiteralPath $ExePath).Path
$script:ExeArgs = if ($ExeArgumentsFile) { (Get-Content -Raw -LiteralPath $ExeArgumentsFile).Trim() } else { '' }
$script:GracefulExit = [bool]$Graceful
# Process ids this script started: Stop-App ends those (and the window process it drives), never every
# process that shares the executable's path (in regeneration mode that is GraalVM's java.exe).
$script:Started = New-Object System.Collections.Generic.List[int]
$script:Language = 'en'
# Each start writes the application's standard error to a new file. UI_FLOWS_STDERR names it for a
# diagnostic native build (its missing-registration warnings); otherwise it goes beside the work
# folder and the run fails on any exception in it: a render pass that throws leaves part of the
# window blank without any other sign.
$script:CheckStderr = -not $env:UI_FLOWS_STDERR
$script:StderrBase = if ($env:UI_FLOWS_STDERR) { $env:UI_FLOWS_STDERR } else { Join-Path $WorkRoot "$Tag-stderr.txt" }
$script:StderrCount = 0
if ($script:CheckStderr) { Get-ChildItem -Path "$($script:StderrBase).*" -ErrorAction SilentlyContinue | Remove-Item -Force }

function Get-AppProcess {
    foreach ($id in $script:Started) {
        $process = Get-Process -Id $id -ErrorAction SilentlyContinue
        if ($process -and $process.Path -eq $script:Exe -and $process.MainWindowHandle -ne 0) { return $process }
        # A JAR launcher starts a java.exe child that owns the window and then exits, so its child
        # is looked up by parent ID whether or not the launcher still runs.
        if ($script:ExeArgs -match '(?:^|\s)-jar\s') {
            $java = Join-Path (Split-Path $script:Exe) 'java.exe'
            foreach ($child in Get-CimInstance Win32_Process -Filter "ParentProcessId=$id AND Name='java.exe'") {
                $window = Get-Process -Id $child.ProcessId -ErrorAction SilentlyContinue
                if ($window -and $window.Path -eq $java -and $window.MainWindowHandle -ne 0) { return $window }
            }
        }
    }
}
function Start-App {
    if (Get-AppProcess) { return }
    $script:StderrCount++
    $extra = @{ RedirectStandardError = "$($script:StderrBase).$($script:StderrCount)" }
    # Keep UI Automation names stable even when a desktop language preference exists.
    $previousLanguage = $env:PEPPOLUTILS_UI_FLOW_LANGUAGE
    try {
        $env:PEPPOLUTILS_UI_FLOW_LANGUAGE = $script:Language
        if ($script:ExeArgs) {
            $started = Start-Process $script:Exe -ArgumentList $script:ExeArgs -PassThru @extra
        } else {
            $started = Start-Process $script:Exe -PassThru @extra
        }
    } finally {
        $env:PEPPOLUTILS_UI_FLOW_LANGUAGE = $previousLanguage
    }
    if ($started) { $script:Started.Add($started.Id) }
    $deadline = (Get-Date).AddSeconds(90)
    while (-not (Get-AppProcess) -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 300 }
    if (-not (Get-AppProcess)) { throw 'window did not appear' }
    Start-Sleep 2
}
function Stop-App {
    if ($script:GracefulExit) {
        # Close the window like a user would; a tracing agent writes its files only on a normal exit.
        $app = Get-AppProcess
        if ($app) {
            try { [void]$app.CloseMainWindow() } catch { }
            # Unsaved generated tabs make the window ask before it closes.
            if (-not $app.WaitForExit(3000)) {
                $discard = Find-Name 'Discard' 4 'Button'
                if ($discard) { Click-Name 'Discard' 'Button' }
            }
            [void]$app.WaitForExit(30000)
        }
    }
    $ids = New-Object System.Collections.Generic.List[int]
    $ids.AddRange($script:Started)
    $window = Get-AppProcess
    if ($window) { $ids.Add($window.Id) }
    foreach ($id in ($ids | Sort-Object -Unique)) {
        try { & taskkill.exe /PID $id /T /F 2>&1 | Out-Null } catch { }
    }
    $script:Started.Clear()
}
function Get-Win { $script:AE::FromHandle((Get-AppProcess).MainWindowHandle) }
# Every top-level window of the app process (main window, dialogs, file choosers).
function Get-Roots {
    $appPid = (Get-AppProcess).Id
    $cond = New-Object System.Windows.Automation.PropertyCondition($script:AE::ProcessIdProperty, $appPid)
    $script:AE::RootElement.FindAll($script:TS::Children, $cond)
}
function Find-Name([string]$name, [int]$seconds = 15, [string]$type = '') {
    $cond = New-Object System.Windows.Automation.PropertyCondition($script:AE::NameProperty, $name)
    $deadline = (Get-Date).AddSeconds($seconds)
    do {
        foreach ($root in Get-Roots) {
            $found = try { $root.FindAll($script:TS::Subtree, $cond) } catch { @() }
            foreach ($el in $found) {
                if (-not $type -or $el.Current.ControlType.ProgrammaticName -eq "ControlType.$type") { return $el }
            }
        }
        Start-Sleep -Milliseconds 300
    } while ((Get-Date) -lt $deadline)
    return $null
}
# Like Find-Name, with a regular expression for the name.
function Find-Regex([string]$pattern, [string]$type = '', [int]$seconds = 15) {
    $deadline = (Get-Date).AddSeconds($seconds)
    do {
        foreach ($root in Get-Roots) {
            $all = try { $root.FindAll($script:TS::Descendants, [System.Windows.Automation.Condition]::TrueCondition) } catch { @() }
            foreach ($el in $all) {
                $n = try { $el.Current.Name } catch { '' }
                if ($n -match $pattern -and (-not $type -or $el.Current.ControlType.ProgrammaticName -eq "ControlType.$type")) { return $el }
            }
        }
        Start-Sleep -Milliseconds 300
    } while ((Get-Date) -lt $deadline)
    return $null
}
Add-Type @'
using System; using System.Runtime.InteropServices;
public static class Mouse {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint dx, uint dy, uint d, UIntPtr e);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X; public int Y; }
  [DllImport("user32.dll")] public static extern IntPtr WindowFromPoint(POINT p);
  [DllImport("user32.dll")] public static extern IntPtr GetAncestor(IntPtr h, uint flags);
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  // Process that owns the top-level window at a screen point (0 when there is none).
  public static uint PidAtPoint(int x, int y) {
    POINT p; p.X = x; p.Y = y;
    IntPtr h = WindowFromPoint(p); if (h == IntPtr.Zero) return 0;
    IntPtr root = GetAncestor(h, 2); if (root == IntPtr.Zero) root = h;   // GA_ROOT
    uint pid; GetWindowThreadProcessId(root, out pid); return pid;
  }
  public static uint ForegroundPid() {
    IntPtr h = GetForegroundWindow(); if (h == IntPtr.Zero) return 0;
    uint pid; GetWindowThreadProcessId(h, out pid); return pid;
  }
}
public static class Win32Text {
  [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern IntPtr SendMessage(IntPtr h, uint msg, IntPtr w, string l);
  [DllImport("user32.dll")] public static extern IntPtr PostMessage(IntPtr h, uint msg, IntPtr w, IntPtr l);
}
'@
# A physical click or keystroke goes to whatever window is under the pointer or in front. If the app
# window moved, changed size or lost focus, that could be another program (the terminal running this
# script), so check the owner first, retry Focus-App once, and fail the step instead of clicking.
function Test-AppPid([uint32]$id) { $app = Get-AppProcess; [bool]($app -and $id -ne 0 -and $app.Id -eq $id) }
function Assert-ClickTarget([int]$x, [int]$y) {
    if (Test-AppPid ([Mouse]::PidAtPoint($x, $y))) { return }
    Focus-App
    if (Test-AppPid ([Mouse]::PidAtPoint($x, $y))) { return }
    throw "click target is not the app window (point $x,$y)"
}
function Assert-KeyTarget {
    if (Test-AppPid ([Mouse]::ForegroundPid())) { return }
    Focus-App
    if (Test-AppPid ([Mouse]::ForegroundPid())) { return }
    throw 'keyboard target is not the app window'
}
function Click-At([int]$x, [int]$y) {
    Assert-ClickTarget $x $y
    [Mouse]::SetCursorPos($x, $y) | Out-Null; Start-Sleep -Milliseconds 100
    Assert-ClickTarget $x $y
    [Mouse]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero); [Mouse]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero)
}
# A right click, as a user opens a context menu (the same checks as Click-At).
function Right-Click-At([int]$x, [int]$y) {
    Assert-ClickTarget $x $y
    [Mouse]::SetCursorPos($x, $y) | Out-Null; Start-Sleep -Milliseconds 100
    Assert-ClickTarget $x $y
    [Mouse]::mouse_event(8, 0, 0, 0, [UIntPtr]::Zero); [Mouse]::mouse_event(16, 0, 0, 0, [UIntPtr]::Zero)
}
function Focus-App { [Mouse]::SetForegroundWindow((Get-AppProcess).MainWindowHandle) | Out-Null; Start-Sleep -Milliseconds 300 }
function Click-Name([string]$name, [string]$type = '', [int]$seconds = 15) {
    $el = Find-Name $name $seconds $type
    if (-not $el) { throw "not found: $name" }
    Focus-App
    $r = $el.Current.BoundingRectangle
    Click-At ([int]($r.X + $r.Width / 2)) ([int]($r.Y + $r.Height / 2))
}
# Click the first element whose name matches a regular expression (any control type unless given).
function Click-Regex([string]$pattern, [string]$type = '', [int]$seconds = 15) {
    $el = Find-Regex $pattern $type $seconds
    if (-not $el) { throw "not found: $pattern" }
    Focus-App
    $r = $el.Current.BoundingRectangle
    Click-At ([int]($r.X + $r.Width / 2)) ([int]($r.Y + $r.Height / 2))
}
# An item of one of the top bar's menus (File unless named; its popup is a window of the app process).
function Click-Menu([string]$itemPattern, [string]$menu = 'File') {
    Click-Name $menu
    Start-Sleep -Milliseconds 700
    $el = Find-Regex $itemPattern 'MenuItem' 10
    if (-not $el) { throw "menu item not found: $itemPattern" }
    $r = $el.Current.BoundingRectangle
    Click-At ([int]($r.X + $r.Width / 2)) ([int]($r.Y + $r.Height / 2))
}
# An item of the Convert menu button; a disabled item carries its reason after the name.
function Click-Convert([string]$itemPattern) {
    Click-Name 'Convert'
    Start-Sleep -Milliseconds 700
    $el = Find-Regex $itemPattern 'MenuItem' 10
    if (-not $el) { throw "convert item not found: $itemPattern" }
    $r = $el.Current.BoundingRectangle
    Click-At ([int]($r.X + $r.Width / 2)) ([int]($r.Y + $r.Height / 2))
}
# Validate with the selected rule set (the split button's main part); a run opens the drawer on its results.
function Run-Validate { Click-Regex '^Validate with ' }
# Opens the drawer when it is closed (the user hid it after a run); an open drawer is left as it is.
function Show-ValidationDrawer { if (Has '^Show validation$') { Click-Name 'Show validation' 'Button' }; Start-Sleep 2 }
function Send-Keys([string]$keys) { Assert-KeyTarget; [System.Windows.Forms.SendKeys]::SendWait($keys); Start-Sleep -Milliseconds 300 }
function Dump-Names([string]$filter = '') {
    foreach ($root in Get-Roots) {
        "== window: '$($root.Current.Name)' [$($root.Current.ClassName)]"
        # The tree can change while it is read (a save swaps the document); skip that pass.
        $all = try { $root.FindAll($script:TS::Descendants, [System.Windows.Automation.Condition]::TrueCondition) } catch { @() }
        foreach ($el in $all) {
            $n = try { $el.Current.Name } catch { $null }
            if ($n -and $n.Length -lt 200 -and (-not $filter -or $n -match $filter)) {
                "  {0,-12} {1} {2}" -f $el.Current.ControlType.ProgrammaticName.Replace('ControlType.', ''), $(if ($el.Current.IsEnabled) { '' } else { '(disabled)' }), $n
            }
        }
    }
}
function Save-Shot([string]$path) {
    $r = (Get-Win).Current.BoundingRectangle
    $bmp = New-Object System.Drawing.Bitmap ([int]$r.Width), ([int]$r.Height)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen([int]$r.X, [int]$r.Y, 0, 0, $bmp.Size)
    $bmp.Save($path); $g.Dispose(); $bmp.Dispose()
}
function Find-DialogChild([string]$id, [string]$class) {
    $cond = New-Object System.Windows.Automation.AndCondition(
        (New-Object System.Windows.Automation.PropertyCondition($script:AE::AutomationIdProperty, $id)),
        (New-Object System.Windows.Automation.PropertyCondition($script:AE::ClassNameProperty, $class)))
    $deadline = (Get-Date).AddSeconds(15)
    while ((Get-Date) -lt $deadline) {
        foreach ($root in Get-Roots) { $el = $root.FindFirst($script:TS::Subtree, $cond); if ($el) { return $el } }
        Start-Sleep -Milliseconds 300
    }
    throw "file dialog control not found: $id $class"
}
# Type a path into the native file dialog and confirm.
function Fill-FileDialog([string]$path) {
    $edit = $null
    $deadline = (Get-Date).AddSeconds(15)
    while (-not $edit -and (Get-Date) -lt $deadline) {
        foreach ($id in '1148', '1001') {
            $cond = New-Object System.Windows.Automation.AndCondition(
                (New-Object System.Windows.Automation.PropertyCondition($script:AE::AutomationIdProperty, $id)),
                (New-Object System.Windows.Automation.PropertyCondition($script:AE::ClassNameProperty, 'Edit')))
            foreach ($root in Get-Roots) { if (-not $edit) { $edit = $root.FindFirst($script:TS::Subtree, $cond) } }
        }
        if (-not $edit) { Start-Sleep -Milliseconds 300 }
    }
    if (-not $edit) { throw 'file dialog name field not found' }
    [Win32Text]::SendMessage([IntPtr]$edit.Current.NativeWindowHandle, 0x000C, [IntPtr]::Zero, $path) | Out-Null
    Start-Sleep -Milliseconds 300
    $button = Find-DialogChild '1' 'Button'
    [Win32Text]::PostMessage([IntPtr]$button.Current.NativeWindowHandle, 0x00F5, [IntPtr]::Zero, [IntPtr]::Zero) | Out-Null
    Start-Sleep 2
}

$work = Join-Path $WorkRoot "work-$Tag"
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory -Force $work | Out-Null
Copy-Item $SampleUbl "$work\ubl.xml"
Copy-Item "$Fixtures\smoke-cii.xml" "$work\cii.xml"
Copy-Item "$Fixtures\smoke-facturx.pdf" "$work\fx.pdf"
$results = [System.Collections.Generic.List[string]]::new()
function FileSha([string]$path) {
    $sha = [Security.Cryptography.SHA256]::Create()
    try { [BitConverter]::ToString($sha.ComputeHash([IO.File]::ReadAllBytes($path))) } finally { $sha.Dispose() }
}

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    $results.Add(('{0}  {1}{2}' -f $(if ($ok) { 'PASS' } else { 'FAIL' }), $name, $(if ($detail) { "  [$detail]" } else { '' })))
}
function Has([string]$pattern) { [bool](Dump-Names $pattern | Where-Object { $_ -notmatch '^==' } | Select-Object -First 1) }
function First([string]$pattern) { (Dump-Names $pattern | Where-Object { $_ -notmatch '^==' } | Select-Object -First 1) -replace '^\s+\S+\s+', '' }
# The generated outputs are tabs of the document row, named "Converted UBL, unsaved" and the like.
function TabNames { (Dump-Names | Select-String '^\s*Button\s+(Converted|France CTC)' | ForEach-Object { ($_.Line.Trim() -replace '^Button\s+', '') } | Select-Object -Unique) -join ' | ' }
function Wait-For([string]$pattern, [int]$seconds = 40) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) { if (Has $pattern) { return $true }; Start-Sleep -Milliseconds 500 }
    return $false
}
function Open-File([string]$path) {
    Click-Name 'Open invoice' 'Button'
    Fill-FileDialog $path
    # The window title names the app, not the file (1.9.8): the file is the document row's first tab.
    $leaf = Split-Path -Leaf $path
    [void](Wait-For ([regex]::Escape($leaf)) 30)
    Start-Sleep 2
}
function Edit-Xml([string]$fileTab = '') {
    # A generated output is the active tab after Generate or Convert and cannot be saved in place:
    # select the file's own tab first.
    if ($fileTab) { Click-Name $fileTab 'Button'; Start-Sleep 1 }
    Click-Regex '^XML(, unsaved changes)?$' 'Button'; Start-Sleep 2
    $rect = (Get-Win).Current.BoundingRectangle
    Click-At ([int]($rect.X + $rect.Width * 0.6)) ([int]($rect.Y + $rect.Height * 0.6)); Start-Sleep 1
    Send-Keys '^{END}'; Send-Keys '<!--smoke-->'; Start-Sleep 1
}
# Worker processes: the same executable (or a JVM) started with --job.
# A worker has no window. A short-lived worker is easy to miss between UI Automation calls, so a
# background job polls the process list for the whole run and records the command lines of the
# windowless processes of this executable.
$workerWatcher = Start-Job -ArgumentList $script:Exe -ScriptBlock {
    param($exe)
    $seen = New-Object System.Collections.Generic.HashSet[int]
    while ($true) {
        foreach ($p in @(Get-Process | Where-Object { $_.Path -eq $exe -and $_.MainWindowHandle -eq 0 })) {
            if ($seen.Add($p.Id)) {
                $line = (Get-CimInstance Win32_Process -Filter "ProcessId=$($p.Id)" -ErrorAction SilentlyContinue).CommandLine
                if ($line -match '--job') { $line }
            }
        }
        Start-Sleep -Milliseconds 50
    }
}
function Get-WorkerLines { @(Receive-Job $workerWatcher -Keep) }
function Shot([string]$name) { if ($env:UI_FLOWS_SHOTS) { Save-Shot (Join-Path $env:UI_FLOWS_SHOTS "$Tag-$name.png") } }

try {
    Stop-App; Start-Sleep 1; Start-App
    # Exercise Tools > Appearance and the title bar's theme menu, then return to Light.
    function Click-Appearance([string]$item) {
        Click-Menu '^Appearance$' 'Tools'; Start-Sleep -Milliseconds 700
        $el = Find-Regex ('^' + $item + '$') 'MenuItem' 10
        if (-not $el) { throw "appearance item not found: $item" }
        $r = $el.Current.BoundingRectangle
        Click-At ([int]($r.X + $r.Width / 2)) ([int]($r.Y + $r.Height / 2)); Start-Sleep 2
    }
    # The theme button is named after the current theme and opens the list of the four.
    function Click-Theme([string]$current, [string]$item) {
        Click-Name "$current theme"; Start-Sleep -Milliseconds 700
        $el = Find-Regex ('^' + $item + '$') 'MenuItem' 10
        if (-not $el) { throw "theme not found: $item" }
        $r = $el.Current.BoundingRectangle
        Click-At ([int]($r.X + $r.Width / 2)) ([int]($r.Y + $r.Height / 2)); Start-Sleep 2
    }
    if (-not (Has '^High Contrast theme$')) {
        Click-Appearance 'Christmas'
        Check 'Christmas appearance shows the start screen and Christmas button' ((Wait-For '^Christmas theme$' 10) -and (Has '^With an invoice open$')) (First '^Christmas theme$')
        Shot 'christmas-start'
        Click-Theme 'Christmas' 'Light'
        Check 'the theme menu switches Christmas to Light' (Wait-For '^Light theme$' 10) (First '^Light theme$')
        Click-Theme 'Light' 'Dark'
        Check 'the theme menu switches Light to Dark' (Wait-For '^Dark theme$' 10) (First '^Dark theme$')
        Click-Theme 'Dark' 'Dimmed'
        Check 'the theme menu switches Dark to Dimmed' (Wait-For '^Dimmed theme$' 10) (First '^Dimmed theme$')
        Click-Theme 'Dimmed' 'Christmas'
        Check 'the theme menu switches Dimmed to Christmas' (Wait-For '^Christmas theme$' 10) (First '^Christmas theme$')
        Click-Appearance 'Light'
        Check 'Light ends the Christmas appearance and the window keeps running' ([bool](Get-AppProcess) -and (Has '^Light theme$')) ''
    }
    # ---- File > New test invoice: the form's defaults (France, Factur-X) are saved, opened and validated
    Click-Name 'New test invoice (beta)' 'Button'
    Check 'New test invoice shows its form' (Wait-For '^Test Seller SARL$' 10) (First '^Test Seller')
    Shot 'new-test-invoice'
    Click-Regex '^Create and open$' 'Button'; Start-Sleep 1
    # Its own folder: the save checks below count the files beside the sample.
    $newDir = Join-Path $WorkRoot "work-$Tag-new"
    if (Test-Path $newDir) { Remove-Item -Recurse -Force $newDir }
    New-Item -ItemType Directory -Force $newDir | Out-Null
    Fill-FileDialog "$newDir\test-invoice.pdf"
    Check 'the test invoice opens and passes' ((Wait-For '^test-invoice\.pdf' 60) -and (Wait-For '^Passed' 90)) (First '^Passed')
    # A standalone XML draws its page first; the validation must still follow. Up goes from France to Belgium.
    Send-Keys '^n'; [void](Wait-For '^Test Seller SARL$' 10); Start-Sleep 1
    Send-Keys '{UP}'; Check 'the country changes the companies' (Wait-For '^Test Seller BV$' 10) (First '^Test Seller')
    Click-Regex '^Create and open$' 'Button'; Start-Sleep 1
    Fill-FileDialog "$newDir\test-invoice.xml"
    Check 'the XML test invoice opens, is drawn and passes' ((Wait-For '^test-invoice\.xml' 60) -and (Wait-For '^Passed' 90) -and (Has '^Page 1 / 1$')) (First '^Passed')
    # Open-File starts from the start screen.
    Stop-App; Start-Sleep 1; Start-App
    # ---- an invoice that refers to two earlier ones: CII has room for one, and the window must say which is missing
    $two = [IO.File]::ReadAllText($SampleUbl)
    $at = $two.IndexOf('ANON-ID', $two.IndexOf('<cac:BillingReference>'))
    [IO.File]::WriteAllText("$newDir\two-earlier.xml", $two.Substring(0, $at) + 'EARLIER-1' + $two.Substring($at + 7), (New-Object System.Text.UTF8Encoding $false))
    Open-File "$newDir\two-earlier.xml"
    Click-Convert '^UBL to CII'
    Check 'a conversion names what it leaves out' ((Wait-For '^The CII leaves out part of the invoice$' 60) -and [bool](Find-Regex 'InvoiceDocumentReference/ID: EARLIER-1' '' 5)) (First 'leaves out')
    Shot 'convert-lost'
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'the converted CII is open all the same' ([bool]((TabNames) -match 'Converted CII')) (TabNames)
    Stop-App; Start-Sleep 1; Start-App
    # ---- standalone UBL XML
    Open-File "$work\ubl.xml"
    Check 'open UBL XML' (Has 'ubl\.xml') (First 'Peppol BIS|ubl2')
    Shot 'open-ubl'
    Click-Regex '^XML(, unsaved changes)?$' 'Button'; Start-Sleep 2
    # XML editor: typing and find (Ctrl+F opens the find bar)
    $rect = (Get-Win).Current.BoundingRectangle
    Click-At ([int]($rect.X + $rect.Width * 0.6)) ([int]($rect.Y + $rect.Height * 0.6)); Start-Sleep 1
    Send-Keys '^{HOME}'; Send-Keys 'x'
    Check 'broken XML is reported in the status bar' (Wait-For '^XML is not currently well-formed\.$' 10) ''
    Send-Keys '{BACKSPACE}'
    Check 'repaired XML clears that status' (Wait-For '^XML is well-formed again\.$' 10) (First 'well-formed')
    Send-Keys '^f'; Start-Sleep 1; Send-Keys 'Invoice'; Send-Keys '{ENTER}'; Send-Keys '{ENTER}'; Start-Sleep 1
    Shot 'xml-find'
    Send-Keys '{ESC}'; Start-Sleep 1
    # Collapse and expand: from the palette and with the editor's own keys. The text must stay as it is (Saved).
    Send-Keys '^+p'; Send-Keys 'collapse all'; Start-Sleep 1; Send-Keys '{ENTER}'; Start-Sleep 1
    Shot 'xml-collapsed'
    Send-Keys '^+p'; Send-Keys 'expand all'; Start-Sleep 1; Send-Keys '{ENTER}'; Start-Sleep 1
    Send-Keys '^+{[}'; Start-Sleep 1; Send-Keys '^+{]}'; Start-Sleep 1
    Check 'collapsing and expanding XML elements leaves the XML saved' ([bool](Get-AppProcess) -and (Has '^XML$') -and -not (Has '^XML, unsaved changes$')) (First '^XML(, unsaved changes)?$')
    # The editor's right-click menu: Copy, Paste and a Peppol lookup of the selection. The third line
    # (CustomizationID) has no schemeID, so the item offers a Directory search; Esc closes the menu and nothing is sent.
    $rect = (Get-Win).Current.BoundingRectangle
    Click-At ([int]($rect.X + $rect.Width * 0.6)) ([int]($rect.Y + $rect.Height * 0.6)); Start-Sleep 1
    Send-Keys '^{HOME}'; Send-Keys '{DOWN}'; Send-Keys '{DOWN}'; Send-Keys '+{END}'; Start-Sleep 1
    Right-Click-At ([int]($rect.X + $rect.Width * 0.6)) ([int]($rect.Y + $rect.Height * 0.6)); Start-Sleep 1
    Check 'the XML editor''s right-click menu offers Copy, Paste and a Peppol lookup of the selection' ([bool](Find-Regex '^Copy$' 'MenuItem' 5) -and [bool](Find-Regex '^Paste$' 'MenuItem' 2) -and [bool](Find-Regex '^Search Peppol Directory for ' 'MenuItem' 2)) (First '^(Search Peppol Directory|Peppol lookup)')
    Shot 'xml-context-menu'
    Send-Keys '{ESC}'; Start-Sleep 1
    Run-Validate
    # Wait for the whole status: its rich text can show "validation finished: " before the counts.
    Check 'validate UBL XML' (Wait-For 'validation finished: 13 errors' 60) (First 'validation finished: \d')
    Check 'the validation findings are visible after a run' ([bool](Find-Regex '^Error, ' 'ListItem' 5) -and -not (Find-Regex '^Error, ' 'ListItem' 5).Current.IsOffscreen) ''
    Shot 'validate-ubl'
    # An explicit run reveals its findings, including when lookup occupied the Document slot.
    Check 'validation drawer opens after a run' (Wait-For '^Hide validation$' 10) ''
    # An open drawer could stay 0px tall, its bar under the status bar; its names are in the tree either way.
    $hide = Find-Name 'Hide validation' 5 'Button'
    $bar = if ($hide) { $hide.Current.BoundingRectangle } else { [System.Windows.Rect]::Empty }
    $window = (Get-Win).Current.BoundingRectangle
    Check 'the open drawer has room for its findings' ($hide -and ($window.Bottom - $bar.Bottom) -gt 3 * $bar.Height) "bar bottom $($bar.Bottom), window bottom $($window.Bottom)"
    Show-ValidationDrawer
    # A finding's card opens in the XML editor above the drawer (under its row when the finding has no
    # place in the XML), so the drawer stays at its own height: maximized, it would cover the editor.
    # Copy finding and Copy report put text on the clipboard; the finding names its rule id.
    Set-Clipboard -Value 'cleared'
    Click-Regex '^Error, ' 'ListItem'; Start-Sleep 1   # selecting a finding opens its card; each finding is a list row named "Error, set, rule. message"
    $finding = 'cleared'
    foreach ($attempt in 1..3) {
        Click-Name 'Copy finding' 'Button'; Start-Sleep 1
        $finding = [string](Get-Clipboard -Raw)
        if ($finding -ne 'cleared') { break }
    }
    $ruleId = if ($finding -match '/ (\S+)') { $Matches[1] } else { '' }
    Check 'Copy finding puts the finding with its rule id on the clipboard' ($finding -match '^\[(Error|Fatal|Warning|Info)\]' -and $ruleId -ne '' -and (Has ([regex]::Escape($ruleId)))) ("rule id: $ruleId; clipboard starts: " + $finding.Substring(0, [Math]::Min(60, $finding.Length)))
    Set-Clipboard -Value 'cleared'
    if (Find-Name 'Copy report' 2 'Button') {
        Click-Name 'Copy report' 'Button'
    } else {
        Click-Name 'More validation actions'
        Click-Name 'Copy report' 'MenuItem'
    }
    Start-Sleep 1
    $report = [string](Get-Clipboard -Raw)
    Check 'Copy report puts the report on the clipboard' ($report.Length -gt 500 -and $ruleId -ne '' -and $report.Contains($ruleId)) ("{0} characters" -f $report.Length)
    Shot 'validate-copy'
    # Selecting a finding opens its card (in the XML editor, or under its row when the finding has no
    # place in the XML); the card's Technical details are collapsed until opened, and the card draws a
    # drop shadow.
    Click-Regex '^(Error|Fatal|Warning), ' 'ListItem'; Start-Sleep 2
    Click-Name 'Technical details, collapsed' 'Button'; Start-Sleep 2
    Check 'validation finding technical details' (Has '^Layer / engine$') (First '^Layer / engine')
    Shot 'validate-technical'
    # Close the drawer so the later clicks into the invoice views land there.
    Click-Name 'Hide validation' 'Button'; Start-Sleep 1
    # France CTC offers its own releases under Rule set, as Auto offers its rule set's (command
    # palette: Validate · France CTC, then back to Validate · Auto for the flows below).
    Send-Keys '^+p'; [void](Wait-For '^Open invoice.*Ctrl\+O$' 10); Send-Keys 'Validate France'; Start-Sleep 1; Send-Keys '{ENTER}'
    [void](Wait-For 'France CTC validation finished: ' 90); Show-ValidationDrawer
    $box = Find-Regex '^Rule set$' 'ComboBox' 8
    Check 'the Rule set combo is visible' ($box -and -not $box.Current.IsOffscreen) ''
    $hide = Find-Name 'Hide validation' 5 'Button'
    if ($box -and $hide) {
        $picker = $box.Current.BoundingRectangle
        $arrow = $hide.Current.BoundingRectangle
        Check 'the rule picker has a single compact control face' ($picker.Height -gt 0 -and $picker.Height -le $arrow.Height + 2) "picker height $($picker.Height), arrow height $($arrow.Height)"
    }
    if ($box) { $box.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Expand() }
    $older = [bool](Find-Regex '^France CTC UBL Invoice 1\.3\.1' '' 10)
    $latest = [bool](Find-Regex '^France CTC UBL Invoice 1\.4-04 \(latest\)$' '' 5)
    Check 'France CTC offers its releases under Rule set' ($latest -and $older) (First '^France CTC UBL Invoice ')
    Send-Keys '{ESC}'
    Shot 'validate-france-ctc'
    Send-Keys '^+p'; [void](Wait-For '^Open invoice.*Ctrl\+O$' 10); Send-Keys 'Validate Auto'; Start-Sleep 1; Send-Keys '{ENTER}'
    Check 'back to Auto' (Wait-For 'Auto validation finished: 13 errors' 90) (First 'validation finished: ')
    if (Has '^Hide validation$') { Click-Name 'Hide validation' 'Button'; Start-Sleep 1 }
    # About page (under the top bar, not a dialog): open it, read the version and the runtime, list the
    # libraries, return with Escape. The invoice is hidden meanwhile and comes back unchanged.
    Click-Menu '^About Fakt-utils' 'About'
    Check 'About page opens' (Wait-For '^Close About$' 10) (First '^Close About$')
    Check 'About shows the version and the runtime' ((Has '^Runtime$') -and (Has $(if ($script:ExeArgs -and $script:ExeArgs -notmatch '-jar ') { '^\d+\.\d+\.\d+$|^development build$' } else { '^\d+\.\d+\.\d+$' }))) (First '^Runtime$')
    Shot 'about'
    if (-not (Has '^2\.4\.5$')) { Click-Name 'Change log' 'TabItem'; Start-Sleep 1 }
    Check 'About shows the change log back to 2.4.5' (Wait-For '^2\.4\.5$' 10) ''
    # The libraries are the tab after the change log.
    if (-not (Has '^\d+ libraries$')) { Click-Name 'Libraries' 'TabItem'; Start-Sleep 1 }
    Check 'About lists the bundled libraries' (Wait-For '^\d+ libraries$' 10) (First '^\d+ libraries$')
    Shot 'about-dependencies'
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'About page closes' (-not (Has '^Close About$')) ''
    # Tools > Peppol code lists (bundled, offline): the search filters the document types, a process
    # link opens the Processes tab on that process, Escape clears the search and then closes the page.
    Click-Menu '^Peppol code lists$' 'Tools'
    Check 'code lists page opens' (Wait-For '^Close Peppol code lists$' 10) ''
    Check 'code lists start on the 351 document types' (Wait-For '^351 rows$' 10) (First ' rows$')
    Click-Name 'Search Document types'; Send-Keys 'billing invoice'; Start-Sleep 1
    Check 'code lists search filters the document types' (Wait-For '^\d+ of 351 rows$' 10) (First ' rows$')
    Shot 'code-lists'
    Click-Regex '::urn:fdc:peppol\.eu:2017:poacc:billing:01:1\.0$' '' 10; Start-Sleep 1
    Check 'a process link opens the Processes tab on it' (Wait-For '^\d+ of 126 rows$' 10) (First ' rows$')
    Check 'the process lists the document types that use it' (Has '^Used by \d+ document types$') (First '^Used by ')
    Shot 'code-lists-process'
    Click-Regex '^Participant identifier schemes'; Start-Sleep 1
    Click-Name 'Search Participant identifier schemes'; Send-Keys '0009'; Start-Sleep 1
    Check 'a participant scheme shows its validation rules' (Wait-For '^Validation rules$' 10) (First 'SIRET|rows$')
    # 0246 (DE:GEBA) is the one row whose text holds a combining mark (U+0308), which Prism lays out through
    # DirectWrite's script analysis; without the JNI metadata of DWRITE_SCRIPT_ANALYSIS the window crashed here.
    Click-Name 'Search Participant identifier schemes'; Send-Keys '^a'; Send-Keys '0246'; Start-Sleep 1
    Check 'the participant scheme with a combining mark shows its details' (Wait-For '^German Electronic Business Address$' 10) (First ' rows$')
    Check 'the window is still running after that scheme' ([bool](Get-AppProcess)) ''
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'Escape first clears the search' ((Has '^Close Peppol code lists$') -and (Has '^106 rows$')) (First ' rows$')
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'code lists page closes' (-not (Has '^Close Peppol code lists$')) ''
    # Ctrl+Shift+P: the command palette finds a command, says why another cannot run, and opens a code.
    Send-Keys '^+p'
    Check 'the command palette opens' (Wait-For '^Open invoice.*Ctrl\+O$' 10) ''
    Send-Keys 'ubl'; Start-Sleep 1
    Check 'the palette finds the conversions' ((Has '^Convert UBL to CII$') -and (Has '^Convert CII to UBL, unavailable: ')) (First '^Convert ')
    Shot 'command-palette'
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'Escape closes the palette' (-not (Has '^Convert CII to UBL, unavailable: ')) ''
    Send-Keys '^+p'; Send-Keys '#0009'; Start-Sleep 1; Send-Keys '{ENTER}'
    Check 'a code of the palette opens on the code lists page' ((Wait-For '^Close Peppol code lists$' 10) -and (Wait-For '^\d+ of 106 rows$' 10)) (First ' rows$')
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'the code lists page of the palette closes' (-not (Has '^Close Peppol code lists$')) ''
    # Tools > Save anonymized copy: a UBL invoice is saved as anonymized XML, away from the work folder.
    $anonDir = Join-Path $WorkRoot "work-$Tag-anonymized"
    if (Test-Path $anonDir) { Remove-Item -Recurse -Force $anonDir }
    New-Item -ItemType Directory -Force $anonDir | Out-Null
    Click-Menu '^Save anonymized copy$' 'Tools'
    Fill-FileDialog "$anonDir\ubl-anonymized.xml"
    Check 'Save anonymized copy writes anonymized UBL XML' ((Wait-For 'Saved an anonymized copy' 60) -and (Test-Path "$anonDir\ubl-anonymized.xml") -and [bool](Select-String -Path "$anonDir\ubl-anonymized.xml" -Pattern 'ANONYMIZED' -Quiet)) (First 'anonymi')
    Click-Convert '^To Factur-X / ZUGFeRD PDF'
    Fill-FileDialog "$anonDir\ubl-facturx.pdf"
    Check 'convert UBL to a Factur-X / ZUGFeRD PDF' ((Wait-For '^Saved ubl-facturx\.pdf$' 60) -and (Test-Path "$anonDir\ubl-facturx.pdf") -and [bool](Find-Regex 'names EN 16931 as its specification' '' 5)) (First 'facturx')
    Shot 'convert-facturx'
    Send-Keys '{ESC}'; Start-Sleep 1
    # To ZUGFeRD XRECHNUNG PDF: the PDF is made only from an invoice that meets XRechnung; otherwise the
    # refusal names the rules it fails. Either outcome is right for this sample.
    Click-Convert '^To ZUGFeRD XRECHNUNG PDF'
    Fill-FileDialog "$anonDir\ubl-xrechnung.pdf"
    Check 'convert UBL to a ZUGFeRD XRECHNUNG PDF or name the XRechnung rules it fails' ((Wait-For '(^Saved ubl-xrechnung\.pdf$|does not meet XRechnung 3\.0)' 60)) (First 'XRechnung')
    Send-Keys '{ESC}'; Start-Sleep 1
    Click-Convert '^UBL to CII'
    Check 'convert UBL to CII' (Wait-For 'Converted CII') (TabNames)
    # The anonymized sample's TaxScheme/ID has no place in CII: the conversion names it before the tab is used.
    Check 'the conversion names what the CII leaves out' (Wait-For 'TaxScheme/ID: ' 15) (First 'leaves out')
    Click-Name 'Close' 'Button'; Start-Sleep 1
    # The file's own tab: its Overview card names the invoice, and a standalone XML has no Original PDF
    # tab; Visualize from XML renders it locally.
    Click-Name 'ubl.xml' 'Button'; Start-Sleep 2
    Click-Regex '^Visualize from XML$' 'Button'; Start-Sleep 1
    Check 'Overview card shows the amounts' ((Has '^Amount due$') -and (Has '^Overview$')) (TabNames)
    # A party without a usable participant ID but with a name offers "Search Directory" instead.
    Check 'Overview has a Peppol lookup button for each party' ((Has '^(Peppol lookup|Search Peppol Directory), Seller$') -and (Has '^(Peppol lookup|Search Peppol Directory), Buyer$')) ''
    Check 'render UBL from its XML (Document card)' (Wait-For 'Page \d+ / \d+' 60) (First 'Page \d+ / \d+')
    Shot 'visualize'
    # strict save of an invalid XML: cancel keeps the file, Save anyway writes it
    Edit-Xml 'ubl.xml'
    Click-Menu '^Save changes$'; [void](Wait-For 'Replace the original invoice')
    Click-Name 'Save changes' 'Button'
    Check 'strict XML save blocks 13 errors' (Wait-For 'Validation found 13 errors') ''
    Shot 'xml-save-blocked'
    Click-Name 'Cancel' 'Button'; Start-Sleep 2
    Check 'cancelled XML save leaves the file unchanged' ((FileSha "$work\ubl.xml") -eq (FileSha $SampleUbl))
    Click-Menu '^Save changes$'; [void](Wait-For 'Replace the original invoice')
    Click-Name 'Save changes' 'Button'; [void](Wait-For 'Validation found 13 errors')
    Click-Name 'Save anyway' 'Button'; [void](Wait-For 'Invoice: saved' 30)
    Check 'Save anyway writes the edited XML' ([bool](Select-String -Path "$work\ubl.xml" -Pattern '<!--smoke-->' -Quiet))
    Check 'converted tabs stay open after the save' ((TabNames) -match 'Converted CII') (TabNames)
    Check 'no staging files left beside the XML' (@(Get-ChildItem $work).Count -eq 3) ((Get-ChildItem $work).Name -join ', ')

    # ---- a missing element: the sample without the seller name (BT-27, the cbc:RegistrationName of
    # the seller's cac:PartyLegalEntity), which BR-06 requires. The finding names the element in the
    # table's Element column; selecting its row moves to the XML tab, where the ghost line, the scope bar
    # and the finding card under the ghost line are drawn (not text, so only the screenshot shows them).
    $missingDir = Join-Path $WorkRoot "work-$Tag-missing"
    if (Test-Path $missingDir) { Remove-Item -Recurse -Force $missingDir }
    New-Item -ItemType Directory -Force $missingDir | Out-Null
    $missingXml = [regex]::new('[ \t]*<cbc:RegistrationName[^\n]*\n').Replace([IO.File]::ReadAllText($SampleUbl), '', 1)
    [IO.File]::WriteAllText("$missingDir\ubl-missing.xml", $missingXml, (New-Object System.Text.UTF8Encoding $false))
    Stop-App; Start-Sleep 1; Start-App
    Open-File "$missingDir\ubl-missing.xml"
    Check 'open UBL XML without the seller name' (Has 'ubl-missing\.xml') ''
    Run-Validate
    Check 'validate UBL XML without the seller name' (Wait-For 'validation finished: \d+ error' 120) (First 'validation finished: \d')
    Show-ValidationDrawer
    Click-Regex 'BR-06\.' 'ListItem'; Start-Sleep 2
    Check 'the table row of a missing element names it' (Has 'BR-06\..*BT-27 Seller name \(missing\)') (First 'BR-06\.')
    Check 'selecting it shows the finding card with the Missing tag and the term' ((Has '^Missing$') -and (Has 'BT-27')) (First '^Missing')
    Check 'the card has its own controls' ((Has '^Close finding$') -and (Has '^Next finding$') -and (Has '^Previous finding$')) ''
    Check 'there is no Show in XML button any more' (-not (Has '^Show in XML$')) ''
    Shot 'missing-element'
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'Escape closes the finding card' (-not (Has '^Close finding$')) ''
    Shot 'validation-table'

    # ---- standalone CII XML
    Stop-App; Start-Sleep 1; Start-App
    Open-File "$work\cii.xml"
    Check 'open CII XML' (Has 'cii\.xml') (First 'cii|CII')
    Run-Validate
    Check 'validate CII XML' (Wait-For 'validation finished: 2 errors') (First 'validation finished: \d')
    Click-Convert '^CII to UBL'
    Check 'convert CII to UBL' (Wait-For 'Converted CII to UBL') (TabNames)
    Edit-Xml 'cii.xml'
    Click-Menu '^Save as$'
    Fill-FileDialog "$work\cii-copy.xml"
    [void](Wait-For 'Validation found 2 errors')
    Click-Name 'Save anyway' 'Button'; Start-Sleep 6
    Check 'Save as writes the copy' ((Test-Path "$work\cii-copy.xml") -and [bool](Select-String -Path "$work\cii-copy.xml" -Pattern '<!--smoke-->' -Quiet))
    Check 'Save as leaves the original unchanged' ((FileSha "$work\cii.xml") -eq (FileSha "$Fixtures\smoke-cii.xml"))

    # ---- Factur-X PDF
    Stop-App; Start-Sleep 1; Start-App
    Open-File "$work\fx.pdf"
    Check 'open Factur-X PDF (embedded XML extracted)' ((Has 'SMOKE-0001') -and (Has 'Factur-X / ZUGFeRD hybrid PDF')) (First 'Factur-X hybrid')
    # The file opens on its Original PDF tab.
    Check 'Original PDF is the default Document view' (Wait-For 'Page 1 / 1' 20) (First 'Page \d+ / \d+')
    Check 'Document card has the Original PDF / Visualize from XML switch' ((Has '^Original PDF$') -and (Has '^Visualize from XML$')) ''
    Shot 'pdf-preview'
    Run-Validate
    Check 'validate Factur-X PDF (XML rules and container)' (Wait-For 'validation finished: 2 errors' 60) ''
    Show-ValidationDrawer
    Check 'drawer line shows the run' (Has '^Validation results: 2 errors') (First '^Validation results: ')
    Click-Name 'Hide validation' 'Button'; Start-Sleep 1
    # Choosing "Visualize from XML" is the user's own action, so it renders then; Original PDF goes back.
    Click-Regex '^Visualize from XML$'
    Check 'render the XML inside the PDF (Document card)' (Wait-For 'Rendered the invoice from its XML' 60) ''
    # Render again and Save PDF as sit in the toolbar's "More document actions" menu.
    Click-Name 'More document actions'; Start-Sleep -Milliseconds 700
    if (-not (Find-Regex '^Save PDF as$' 'MenuItem' 3)) { Send-Keys '{ESC}'; Start-Sleep -Milliseconds 300; Click-Name 'More document actions'; Start-Sleep 1 }
    Check 'Save PDF as is offered with the rendering' ([bool](Find-Regex '^Save PDF as$' 'MenuItem' 5)) ''
    Send-Keys '{ESC}'; Start-Sleep -Milliseconds 300
    Click-Regex '^Original PDF$'; Start-Sleep 2
    Check 'Original PDF shows the page again' (Wait-For 'Page 1 / 1' 20) (First 'Page \d+ / \d+')
    Edit-Xml
    $before = (FileSha "$work\fx.pdf")
    Click-Menu '^Save changes$'; [void](Wait-For 'Replace the original invoice')
    Click-Name 'Save changes' 'Button'
    Check 'strict PDF save blocks 2 errors' (Wait-For 'Validation found 2 errors' 60) ''
    Shot 'pdf-save-blocked'
    Click-Name 'Cancel' 'Button'; Start-Sleep 2
    Check 'cancelled PDF save leaves the file unchanged' ((FileSha "$work\fx.pdf") -eq $before)
    Click-Menu '^Save changes$'; [void](Wait-For 'Replace the original invoice')
    Click-Name 'Save changes' 'Button'; [void](Wait-For 'Validation found 2 errors' 60)
    Click-Name 'Save anyway' 'Button'
    $saved = Wait-For 'Invoice: saved' 60
    Check 'Save anyway rewrites the PDF' ($saved -and (FileSha "$work\fx.pdf") -ne $before) ("{0} bytes" -f (Get-Item "$work\fx.pdf").Length)
    Check 'no staging files left beside the PDF' (@(Get-ChildItem $work).Count -eq 4) ((Get-ChildItem $work).Name -join ', ')
    # reopen the saved PDF: it must still be a readable Factur-X file
    Stop-App; Start-Sleep 1; Start-App
    Open-File "$work\fx.pdf"
    Check 'reopen the saved PDF' ((Has 'SMOKE-0001') -and (Has 'Factur-X / ZUGFeRD hybrid PDF'))
    Run-Validate
    Check 'validate the saved PDF' (Wait-For 'validation finished: 2 errors' 60) ''
    Shot 'pdf-validate'
    # Save anonymized copy of a Factur-X PDF: a new Factur-X PDF drawn from the anonymized XML.
    $beforeAnonymize = (FileSha "$work\fx.pdf")
    Click-Menu '^Save anonymized copy$' 'Tools'
    Fill-FileDialog "$anonDir\fx-anonymized.pdf"
    $anonPdf = (Wait-For 'Saved an anonymized copy' 90) -and (Test-Path "$anonDir\fx-anonymized.pdf")
    Check 'Save anonymized copy writes an anonymized Factur-X PDF' ($anonPdf -and ([IO.File]::ReadAllText("$anonDir\fx-anonymized.pdf").StartsWith('%PDF'))) (First 'anonymi')
    Check 'the anonymized copy leaves the PDF unchanged' ((FileSha "$work\fx.pdf") -eq $beforeAnonymize -and @(Get-ChildItem $work).Count -eq 4) ((Get-ChildItem $work).Name -join ', ')

    # ---- Factur-X PDF whose page embeds raster images (RGB, JPEG, DeviceCMYK, ICC-based RGB)
    # The preview of such a page runs the AWT image and LittleCMS code; an image that lacks their
    # native registrations never finishes rendering ("Rendering page 1..." stays on screen).
    Copy-Item "$Fixtures\smoke-facturx-images.pdf" "$work\images.pdf"
    Stop-App; Start-Sleep 1; Start-App
    Open-File "$work\images.pdf"
    Check 'open Factur-X PDF with raster images' ((Has 'SMOKE-0001') -and (Has 'Factur-X / ZUGFeRD hybrid PDF')) (First 'Factur-X hybrid')
    $timer = [Diagnostics.Stopwatch]::StartNew()
    # A page's image view is named "PDF page 1 of N, zoom 100%" only once its image is in place.
    $rendered = Wait-For 'PDF page 1 of \d+, zoom \d+%' 30
    $timer.Stop()
    Check 'PDF preview with raster images renders within 30 s' $rendered ("{0:N1} s; {1}" -f $timer.Elapsed.TotalSeconds, (First 'PDF page \d+ of \d+, zoom|Page \d+ / \d+'))
    Shot 'pdf-images-preview'

    # ---- Peppol search field (offline): Enter on an empty field opens the panel and sends nothing; a
    # name shows the Directory filters and Search, a participant ID shows Look up and no filters.
    Stop-App; Start-Sleep 1; Start-App
    Click-Name 'Search Peppol' 'Edit'; Start-Sleep 1
    Send-Keys '{ENTER}'; Start-Sleep 1
    Check 'Enter on an empty Peppol search field opens the lookup panel' (Has '^Close Peppol lookup$') ''
    Check 'the title bar and panel each expose their own search field' ([bool](Find-Name 'Search Peppol' 2 'Edit') -and [bool](Find-Name 'Search Peppol lookup panel' 2 'Edit')) ''
    Click-Name 'Search Peppol lookup panel' 'Edit'
    Send-Keys 'Acme'; Start-Sleep 1
    Check 'a name shows the Directory filters and Search' ((Has '^Billing invoice$') -and (Has '^Country$') -and (Has '^Search$')) (First '^Search$|^Look up$')
    Send-Keys '^a'; Send-Keys '0225:152857363'; Start-Sleep 1
    Check 'a participant ID shows Look up and no filters' ((Has '^Look up$') -and -not (Has '^Billing invoice$')) (First '^Search$|^Look up$')
    Send-Keys '{ESC}'; Start-Sleep 1
    Check 'Esc closes the lookup panel without a search' (-not (Has '^Close Peppol lookup$')) ''

    Send-Keys '^l'
    Check 'Ctrl+L opens the lookup panel' (Wait-For '^Close Peppol lookup$' 8) ''
    Check 'Ctrl+L focuses the panel search field' ($script:AE::FocusedElement.Current.Name -eq 'Search Peppol lookup panel') ''
    Send-Keys '^l'
    Start-Sleep -Milliseconds 300
    Check 'a second Ctrl+L closes the lookup panel' (-not (Has '^Close Peppol lookup$')) ''
    Send-Keys '^l'
    Check 'Ctrl+L opens the lookup panel again' (Wait-For '^Close Peppol lookup$' 8) ''
    Click-Name 'Search Peppol' 'Edit'
    Send-Keys '^l'
    Check 'repeated Ctrl+L returns focus to the open panel' ($script:AE::FocusedElement.Current.Name -eq 'Search Peppol lookup panel') ''
    Send-Keys '{ESC}'
    Start-Sleep -Milliseconds 300
    Check 'Esc closes lookup after Ctrl+L' (-not (Has '^Close Peppol lookup$')) ''

    Send-Keys '^+p'; Send-Keys 'Peppol lookup'
    Check 'palette lists the Peppol lookup command' (Wait-For '^Peppol lookup, .*Ctrl\+L$' 8) ''
    Send-Keys '{ENTER}'
    Check 'palette opens and focuses the panel search field' ((Wait-For '^Close Peppol lookup$' 8) -and $script:AE::FocusedElement.Current.Name -eq 'Search Peppol lookup panel') ''
    Send-Keys '{ESC}'

    # ---- Peppol lookup (network): only with UI_FLOWS_NETWORK=1, so the default smoke stays offline
    if ($env:UI_FLOWS_NETWORK -eq '1') {
        Stop-App; Start-Sleep 1; Start-App
        # About > Check for updates asks GitHub for the newest release; ESC closes its answer without opening a page.
        Click-Menu '^Check for updates$' 'About'
        Check 'Check for updates answers' (Wait-For '^Fakt-utils (is up to date|\d+\.\d+\.\d+ is available)$' 40) (First '^Fakt-utils (is|\d)')
        Shot 'check-for-updates'
        Send-Keys '{ESC}'; Start-Sleep 1
        # A page that opens and closes afterwards must not bring the progress scrim back over the start screen.
        Click-Menu '^About Fakt-utils' 'About'; [void](Wait-For '^Close About$' 10)
        Send-Keys '{ESC}'; Start-Sleep 1
        Check 'no progress scrim returns after a page closes' ((Wait-For '^With an invoice open$' 10) -and -not (Has '^(Processing|Checking for updates)')) (First '^(Processing|Checking for updates)')
        # Enter in the top bar's field opens the lookup panel and starts the lookup.
        Click-Name 'Search Peppol' 'Edit'; Start-Sleep 1
        Send-Keys '0225:152857363'; Send-Keys '{ENTER}'
        $completedLookup = '^Results for .+, checked .+ in Production and Test$'
        $found = Wait-For '^Results for 0225:152857363, checked .+ in Production and Test$' 90
        Check 'Peppol lookup of 0225:152857363 answers' $found (First '^Test environment|Lookup')
        if ($found) {
            if (Has '^High Contrast theme$') {
                foreach ($environment in 'Test', 'Production') {
                    $radioName = "^$environment environment,"
                    Click-Regex $radioName 'RadioButton'
                    $radio = Find-Regex $radioName 'RadioButton' 5
                    Check "High Contrast pointer selects $environment" ($radio.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Current.IsSelected) $radio.Current.Name
                }
            }
            Click-Name (First '^Test environment') 'RadioButton'; Start-Sleep 2
            Check 'Peppol lookup lists document types' (Wait-For '^Document types \([1-9]\d*\)' 60) (First '^Document types \(')
            $toggle = First '^Document types \([1-9]\d*\)'
            if ($toggle) { Click-Name $toggle ''; Start-Sleep 2 }
            $group = Find-Regex 'document type(,.*)?$' 'Group' 20
            if ($group) {
                try { $group.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Expand() } catch { }
                Start-Sleep 3
            }
            Check 'a document type expands to its transport profile and endpoint' ($group -and (Wait-For 'Transport profile|Endpoint URL' 15)) (First 'Transport profile|Endpoint URL')
            Shot 'lookup-doctype'
            Click-Name 'Close Peppol lookup' 'Button'; Start-Sleep 1
            Check 'Close removes the lookup panel' (-not (Has '^Close Peppol lookup$')) ''
        }
        # A name searches the Production and Test Peppol Directories; the results say where they come from.
        Click-Name 'Search Peppol' 'Edit'; Start-Sleep 1
        Send-Keys '^a'; Send-Keys 'Peppol'; Send-Keys '{ENTER}'
        $searched = Wait-For '^Production Directory, \d' 60
        Check 'Peppol Directory search answers in both environments' ($searched -and (Has '^Test Directory, (\d|Asked|Search failed)')) (First '^(Production|Test) Directory, ')
        Check 'Directory results say they come from the Directory' (Has '^From the Peppol Directory.') ''
        Shot 'directory-search'
        # A copy button copies the participant ID and says so: a check mark and a note at the foot of the panel.
        $copy = Find-Regex '^Copy participant ID ' 'Button' 5
        if ($copy) {
            $copiedId = $copy.Current.Name.Substring('Copy participant ID '.Length)
            Set-Clipboard -Value 'cleared'
            $copy.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke(); Start-Sleep -Milliseconds 400
            Check 'a copy button copies the participant ID and says Copied' ((([string](Get-Clipboard -Raw)).Trim() -eq $copiedId) -and (Has ('^Copied ' + [regex]::Escape($copiedId) + '$'))) (First '^Copied ')
            Shot 'directory-copied'
        } else {
            Check 'Directory results have copy buttons' $false (First '^Showing \d+ of ')
        }
        Check 'Show 20 more is offered for a search with many results' (Has '^Show \d+ more$') (First '^Showing \d+ of ')
        if (Has '^Show \d+ more$') {
            # The button is under the list, below the visible part of the panel: press it through UI Automation.
            (Find-Regex '^Show \d+ more$' 'Button' 5).GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
            Check 'Show 20 more adds the next page' (Wait-For '^Showing (2[1-9]|3\d|40) of ' 60) (First '^Showing \d+ of ')
        }
        $resultCondition = New-Object System.Windows.Automation.PropertyCondition($script:AE::HelpTextProperty,
            'Looks up this participant live on the Peppol Production and Test networks')
        $result = $null
        foreach ($root in Get-Roots) { if (-not $result) { $result = $root.FindFirst($script:TS::Subtree, $resultCondition) } }
        if ($result) {
            $result.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
            Check 'a Directory result opens its live lookup with a link back' ((Wait-For $completedLookup 90) -and (Has '^Back to the Directory results for Peppol$')) (First '^Test environment|^Back to')
            Click-Name 'Back to the Directory results for Peppol'; Start-Sleep 1
            Check 'the link back shows the Directory results again' (Has '^From the Peppol Directory.') ''
            # A result opened from the Test Directory shows its Test answer, even when Production answers first.
            if (Find-Regex '^Test Directory, [1-9]' '' 5) {
                Click-Regex '^Test Directory, [1-9]' ''; Start-Sleep 2
                $testResult = $null
                foreach ($root in Get-Roots) { if (-not $testResult) { $testResult = $root.FindFirst($script:TS::Subtree, $resultCondition) } }
                if ($testResult) {
                    $testResult.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
                    Check 'the Test Directory participant lookup completes' (Wait-For $completedLookup 90) ''
                    $testTile = Find-Regex '^Test environment' 'RadioButton' 10
                    $selected = try { $testTile.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Current.IsSelected } catch { $false }
                    Check 'a Test Directory result opens on its Test answer' $selected (First '^Test environment')
                    Click-Name 'Back to the Directory results for Peppol'; Start-Sleep 1
                } else {
                    Check 'the Test Directory lists a result that can be looked up' $false (First '^Showing \d+ of ')
                }
            }
        } else {
            Check 'the Directory search lists a result that can be looked up' $false (First '^Showing \d+ of ')
        }
        # A changed filter runs the shown search again, never new text in the field (a party's name, an
        # unfinished edit): that waits for Enter or Search.
        Click-Name 'Search Peppol lookup panel' 'Edit'; Start-Sleep 1
        Send-Keys '^a'; Send-Keys 'Unsent draft'; Start-Sleep 1
        # Toggled through UI Automation: the box's tooltip can cover it for a mouse click.
        (Find-Name 'Billing invoice' 15 'CheckBox').GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern).Toggle(); Start-Sleep 5
        Check 'a filter change does not send new text in the field' (-not (Has 'for .Unsent draft.')) (First '^Directory results for|^Searching')
        (Find-Name 'Billing invoice' 15 'CheckBox').GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern).Toggle(); Start-Sleep 1
        Click-Name 'Close Peppol lookup' 'Button'; Start-Sleep 1
        # A party's "Peppol lookup" button looks up that party's participant ID at once, in place of the Document card.
        Stop-App; Start-Sleep 1; Start-App
        Open-File $SampleUbl
        $party = $null
        foreach ($name in '^Peppol lookup, Seller$', '^Peppol lookup, Buyer$') {
            $candidate = Find-Regex $name 'Button' 5
            if ($candidate -and $candidate.Current.IsEnabled) { $party = $candidate; break }
        }
        if ($party) {
            Click-Regex ('^' + [regex]::Escape($party.Current.Name) + '$') 'Button'
            Check 'a party Peppol lookup button opens the lookup and answers' (Wait-For $completedLookup 90) (First '^Test environment|Lookup')
            Shot 'lookup-party'
            Send-Keys '{ESC}'; Start-Sleep 1
            # The pointer still rests on the party button, so the first Esc may only hide its tooltip.
            if (Has '^Close Peppol lookup$') { Send-Keys '{ESC}'; Start-Sleep 1 }
            Check 'Esc closes the lookup panel' (-not (Has '^Close Peppol lookup$')) ''
        } else {
            Check 'sample invoice has no party with a Peppol participant ID (party lookup skipped)' $true ''
        }
    }
    # ---- Print the rendering to a PDF file; without that Windows printer only the dialog's Cancel is checked
    Stop-App; Start-Sleep 1; Start-App
    Open-File "$work\cii.xml"
    [void](Wait-For '^Page 1 / \d+$' 40)
    if (Has '^Print$') {
        $pdfPrinter = 'Microsoft Print to PDF'
        function Open-PrintDialog {
            (Find-Name 'Print' 15 'Button').GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
            Find-DialogChild '1' 'Button'
        }
        function Press([System.Windows.Automation.AutomationElement]$button) {
            [Win32Text]::PostMessage([IntPtr]$button.Current.NativeWindowHandle, 0x00F5, [IntPtr]::Zero, [IntPtr]::Zero) | Out-Null
        }
        [void](Open-PrintDialog)
        Shot 'print-dialog'
        Press (Find-DialogChild '2' 'Button')
        Check 'Cancel in the print dialog prints nothing' (Wait-For '^Printing cancelled\.$' 15) (First '^Print')
        if (Get-Printer -Name $pdfPrinter -ErrorAction SilentlyContinue) {
            $printed = Join-Path $WorkRoot "$Tag-printed.pdf"
            if (Test-Path $printed) { Remove-Item -Force $printed }
            $ok = Open-PrintDialog
            # Select the printer by name (CB_SELECTSTRING) and tell the dialog (CBN_SELCHANGE).
            $combo = [IntPtr](Find-DialogChild '1139' 'ComboBox').Current.NativeWindowHandle
            [Win32Text]::SendMessage($combo, 0x014D, [IntPtr]::new(-1), $pdfPrinter) | Out-Null
            [Win32Text]::PostMessage([Mouse]::GetAncestor($combo, 1), 0x0111, [IntPtr]((1 -shl 16) -bor 1139), $combo) | Out-Null
            Start-Sleep 1
            Press $ok
            # The printer driver asks for the file name, in a window that may belong to another process.
            $nameField = $null
            $fieldCondition = New-Object System.Windows.Automation.AndCondition(
                (New-Object System.Windows.Automation.PropertyCondition($script:AE::AutomationIdProperty, '1001')),
                (New-Object System.Windows.Automation.PropertyCondition($script:AE::ClassNameProperty, 'Edit')))
            $deadline = (Get-Date).AddSeconds(30)
            while (-not $nameField -and (Get-Date) -lt $deadline) {
                Start-Sleep -Milliseconds 500
                $windows = @(Get-Roots) + @($script:AE::RootElement.FindAll($script:TS::Children, (New-Object System.Windows.Automation.PropertyCondition($script:AE::ClassNameProperty, '#32770'))))
                foreach ($window in $windows) {
                    if (-not $nameField) { $nameField = try { $window.FindFirst($script:TS::Subtree, $fieldCondition) } catch { $null } }
                }
            }
            if ($nameField) {
                [Win32Text]::SendMessage([IntPtr]$nameField.Current.NativeWindowHandle, 0x000C, [IntPtr]::Zero, $printed) | Out-Null
                Start-Sleep -Milliseconds 300
                $dialog = $nameField
                while ($dialog -and $dialog.Current.ClassName -ne '#32770') { $dialog = [System.Windows.Automation.TreeWalker]::RawViewWalker.GetParent($dialog) }
                Press ($dialog.FindFirst($script:TS::Subtree, (New-Object System.Windows.Automation.AndCondition(
                    (New-Object System.Windows.Automation.PropertyCondition($script:AE::AutomationIdProperty, '1')),
                    (New-Object System.Windows.Automation.PropertyCondition($script:AE::ClassNameProperty, 'Button'))))))
            }
            $sent = Wait-For '^Sent to printer\.$' 60
            Start-Sleep 3
            $size = if (Test-Path $printed) { (Get-Item $printed).Length } else { 0 }
            Check 'Print writes the rendering to a PDF' ($sent -and $size -gt 2000) "$size bytes; $(First '^(Sent to printer|Print)')"
        } else {
            Check "$pdfPrinter is not installed (printing skipped)" $true ''
        }
        Shot 'printed'
    } else {
        Check 'the rendering offers Print' $false (First '^Page ')
    }
    # ---- Every other language: the start screen and an opened invoice show the texts of its bundle
    $bundles = Join-Path $PSScriptRoot '..\..\facturx-desktop\src\main\resources\com\facturxutils\desktop'
    foreach ($language in 'fr', 'de', 'es', 'nl') {
        $texts = @{}
        Get-Content -Encoding UTF8 -LiteralPath (Join-Path $bundles "messages_$language.properties") |
            ForEach-Object { $pair = $_ -split '=', 2; if ($pair.Count -eq 2) { $texts[$pair[0]] = $pair[1] } }
        Stop-App; Start-Sleep 1
        $script:Language = $language; Start-App
        $start = Find-Name $texts['new.test.invoice.beta'] 15 'Button'
        $open = Find-Name $texts['open.invoice'] 5 'Button'
        if ($open) {
            Click-Name $texts['open.invoice'] 'Button'
            Fill-FileDialog "$work\cii.xml"
        }
        Check "the window speaks $language" ([bool]$start -and (Wait-For ('^' + [regex]::Escape($texts['overview']) + '$') 30)) $texts['overview']
        Start-Sleep 5
        Shot "language-$language"
    }
    $script:Language = 'en'
    $workers = Get-WorkerLines
    Check 'worker used' ($workers.Count -gt 0) (($workers | Select-Object -First 1) -join '; ')
} catch {
    Check 'SCRIPT ERROR' $false ($_.Exception.Message + ' @ line ' + $_.InvocationInfo.ScriptLineNumber)
    try { Save-Shot (Join-Path $WorkRoot "$Tag-error.png") } catch { }
} finally {
    Stop-App
    if ($script:CheckStderr) {
        $thrown = @(Get-ChildItem -Path "$($script:StderrBase).*" -ErrorAction SilentlyContinue |
            Select-String -Pattern '^(Exception in thread|[\w.$]+(Exception|Error)(:|$)|cache\w+Fields error)')
        Check 'no exception on the standard error' ($thrown.Count -eq 0) (($thrown | Select-Object -First 3 | ForEach-Object { $_.Line }) -join ' | ')
    }
    Stop-Job $workerWatcher -ErrorAction SilentlyContinue
    Remove-Job $workerWatcher -Force -ErrorAction SilentlyContinue
}
$results
if ($results | Where-Object { $_ -like 'FAIL*' }) { exit 1 }
