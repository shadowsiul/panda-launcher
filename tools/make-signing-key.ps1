# Makes the private key that signs Panda Launcher releases. Run it once, through make-signing-key.bat.
$folder = Join-Path $HOME 'panda-launcher-key'
$key = Join-Path $folder 'panda.p12'
if (Test-Path $key) {
    Write-Host "You already have a key in $folder. Keep using it: a new one couldn't update installed copies."
    exit 0
}

$places = @("$env:JAVA_HOME\bin\keytool.exe", "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe",
    "$env:LOCALAPPDATA\Programs\Android Studio\jbr\bin\keytool.exe")
$keytool = $places | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $keytool) { $keytool = (Get-Command keytool -ErrorAction SilentlyContinue).Source }
if (-not $keytool) {
    Write-Host "Couldn't find keytool, which comes with Android Studio. Install Android Studio or Java, then try again."
    exit 1
}

$bytes = New-Object byte[] 24
$random = [Security.Cryptography.RandomNumberGenerator]::Create()
$random.GetBytes($bytes)
$password = -join ($bytes | ForEach-Object { $_.ToString('x2') })

New-Item -ItemType Directory -Force $folder | Out-Null
& $keytool -genkeypair -keystore $key -storetype PKCS12 -storepass $password -keypass $password -alias panda `
    -keyalg RSA -keysize 4096 -validity 18250 -dname 'CN=Panda Launcher'
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $key)) {
    Write-Host "Making the key failed. See the message above."
    exit 1
}
[IO.File]::WriteAllText((Join-Path $folder 'SIGNING_KEY.txt'), [Convert]::ToBase64String([IO.File]::ReadAllBytes($key)))
[IO.File]::WriteAllText((Join-Path $folder 'SIGNING_PASSWORD.txt'), $password)

Write-Host ""
Write-Host "Done. Your key is in $folder"
Write-Host "Add two repository secrets on the GitHub page that opens now. Copy each value from the text file of the same name:"
Write-Host "  SIGNING_KEY"
Write-Host "  SIGNING_PASSWORD"
Write-Host "Back up that folder and don't share it. Without this key you can't update installed copies."
if ($env:OS -eq 'Windows_NT') {
    Start-Process $folder
    Start-Process 'https://github.com/shadowsiul/panda-launcher/settings/secrets/actions'
}
