.\gradlew.bat assembleDebug assembleDebugAndroidTest --console=plain
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed." }

$serials = adb devices | ForEach-Object { $_.Trim() } |
    Where-Object { $_ -match '^\S+\s+device$' } |
    ForEach-Object { ($_ -split '\s+')[0] }

if ($serials.Count -lt 2) {
    throw "Expected 2 authorized USB devices, found $($serials.Count). Run 'adb devices -l'."
}

foreach ($s in $serials) {
    $model = (adb -s $s shell getprop ro.product.model).Trim()
    Write-Host "`n=== Testing $model ($s) ===" -ForegroundColor Cyan

    adb -s $s install -r app/build/outputs/apk/debug/app-debug.apk
    if ($LASTEXITCODE -ne 0) { throw "App APK install failed on $model ($s)." }

    adb -s $s install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    if ($LASTEXITCODE -ne 0) { throw "Test APK install failed on $model ($s)." }

    adb -s $s logcat -c
    adb -s $s shell am instrument -w com.example.zoomart.test/androidx.test.runner.AndroidJUnitRunner

    Write-Host "--- Frame Profile ($model) ---" -ForegroundColor Yellow
    adb -s $s logcat -d -s ZoomArtFrames ZoomArtReview
}