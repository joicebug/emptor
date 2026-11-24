# 真机调试小工具：不依赖 Android Studio，只用 adb。
# 用法（在仓库根目录）：powershell -File tools\dev\android.ps1 <命令> [参数]
#   devices            列出设备
#   install [apk]      安装（默认 app\build\outputs\apk\debug\app-debug.apk，自动找当前日期最新的一份）
#   launch             启动主界面
#   shot [名字]        截图到 _tmp\shots\（默认按时间命名），并打印路径
#   logs [标签过滤]    抓最近 200 行 logcat（默认只看本应用 + 崩溃）
#   clear              清 logcat
#   dump               导出当前界面的 UI 树到 _tmp\shots\ui.xml
#   tap X Y            点屏幕坐标
#   text 文字          往当前焦点输入文字（空格用 %s）
#   key 事件           发按键，如 key BACK / HOME / ENTER
#   size               打印屏幕分辨率（换算截图坐标用）

param(
    [Parameter(Position = 0)][string]$Command = "devices",
    [Parameter(Position = 1)][string]$Arg1 = "",
    [Parameter(Position = 2)][string]$Arg2 = ""
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$pkg = "com.emptor.app"
$adbDefault = "F:\dsh\toolchain\android-sdk\platform-tools\adb.exe"

$adb = $adbDefault
if (-not (Test-Path $adb)) {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { $adb = $cmd.Source } else { throw "找不到 adb：$adbDefault 也不在 PATH 里" }
}

function Invoke-Adb {
    param([string[]]$AdbArgs)
    & $adb @AdbArgs
}

function Get-Devices {
    $out = Invoke-Adb @("devices")
    $lines = $out | Where-Object { $_ -match "^\S+\s+(device|offline|unauthorized)$" }
    return $lines
}

function Assert-Device {
    $lines = Get-Devices
    if (-not $lines) { throw "没有连接的设备：请用 USB 线连手机、开「开发者选项 → USB 调试」，并在手机上点「允许」。" }
    if ($lines -match "unauthorized") { throw "设备未授权：看手机屏幕上的「允许 USB 调试」弹窗，勾「始终允许」再点确定。" }
    if ($lines -match "offline") { throw "设备 offline：拔插一次 USB，或在手机上「撤销 USB 调试授权」后重连。" }
}

function Get-ShotDir {
    $dir = Join-Path $repo "_tmp\shots"
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    return $dir
}

switch ($Command.ToLower()) {
    "devices" {
        $lines = Get-Devices
        if (-not $lines) { "没有设备。检查：USB 线、开发者选项已开、USB 调试已开、连接方式选「传输文件」。" }
        else { $lines | ForEach-Object { $_ } }
    }
    "install" {
        Assert-Device
        $apk = $Arg1
        if (-not $apk) {
            # 按 ABI 分包后没有 app-debug.apk 了（P20）：
            # 先读设备的 ro.product.cpu.abi，再选 arm64-v8a / x86_64 的包。
            $abi = (Invoke-Adb @("shell", "getprop", "ro.product.cpu.abi") | Out-String).Trim()
            $outDir = Join-Path $repo "app\build\outputs\apk\debug"
            $candidates = @()
            if ($abi -match "arm64") { $candidates += "app-arm64-v8a-debug.apk" }
            elseif ($abi -match "x86_64") { $candidates += "app-x86_64-debug.apk" }
            $candidates += "app-debug.apk"   # 万一又切回整包，仍能装
            foreach ($name in $candidates) {
                $candidate = Join-Path $outDir $name
                if (Test-Path $candidate) { $apk = $candidate; break }
            }
            if (-not $apk) {
                throw "找不到与设备 ABI（$abi）匹配的 APK：$outDir\（先构建 :app:assembleDebug）"
            }
            "设备 ABI：$abi"
        }
        if (-not (Test-Path $apk)) { throw "找不到 APK：$apk（先构建 :app:assembleDebug）" }
        "安装 $apk"
        Invoke-Adb @("install", "-r", "-d", $apk)
    }
    "launch" {
        Assert-Device
        # 主 Activity 名随分支可能变，先用 monkey 兜底
        $r = Invoke-Adb @("shell", "monkey", "-p", $pkg, "-c", "android.intent.category.LAUNCHER", "1")
        $r | Select-Object -Last 3
    }
    "shot" {
        Assert-Device
        $name = $Arg1
        if (-not $name) { $name = "shot_" + (Get-Date -Format "yyyyMMdd_HHmmss") }
        $dir = Get-ShotDir
        $remote = "/sdcard/emptor_shot.png"
        Invoke-Adb @("shell", "screencap", "-p", $remote) | Out-Null
        $local = Join-Path $dir ($name + ".png")
        Invoke-Adb @("pull", $remote, $local) | Out-Null
        Invoke-Adb @("shell", "rm", "-f", $remote) | Out-Null
        "截图：$local"
    }
    "logs" {
        Assert-Device
        $tag = $Arg1
        if ($tag) {
            Invoke-Adb @("logcat", "-d", "-v", "time", "-t", "200", "-s", $tag) 
        } else {
            Invoke-Adb @("logcat", "-d", "-v", "brief", "-t", "300", "*:E", "Emptor:*", "AndroidRuntime:E", "System.err:W")
        }
    }
    "clear" {
        Assert-Device
        Invoke-Adb @("logcat", "-c")
        "已清空 logcat"
    }
    "dump" {
        Assert-Device
        $dir = Get-ShotDir
        $remote = "/sdcard/emptor_ui.xml"
        Invoke-Adb @("shell", "uiautomator", "dump", $remote) | Out-Null
        $local = Join-Path $dir "ui.xml"
        Invoke-Adb @("pull", $remote, $local) | Out-Null
        "UI 树：$local"
    }
    "tap" {
        Assert-Device
        if (-not $Arg2) { throw "用法：android.ps1 tap X Y" }
        Invoke-Adb @("shell", "input", "tap", $Arg1, $Arg2)
    }
    "text" {
        Assert-Device
        if ($Arg1 -match " ") { throw "文字里有空格请写成 %s" }
        Invoke-Adb @("shell", "input", "text", $Arg1)
    }
    "key" {
        Assert-Device
        Invoke-Adb @("shell", "input", "keyevent", $Arg1)
    }
    "size" {
        Assert-Device
        Invoke-Adb @("shell", "wm", "size")
    }
    default {
        "未知命令：$Command"
        "可用：devices / install / launch / shot / logs / clear / dump / tap / text / key / size"
    }
}