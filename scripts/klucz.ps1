# Tworzy staly klucz podpisu MEK-a na Twoim komputerze z Windows. Uruchamiasz go TY, raz.
# Nic nie wysyla: klucz zostaje w folderze mek-klucz, a do GitHuba wklejasz go sam.
param([string]$Folder = (Join-Path $HOME 'mek-klucz'), [switch]$BezOkien)
$ErrorActionPreference = 'Stop'
$pfx = Join-Path $Folder 'mek.pfx'; $bundle = Join-Path $Folder 'bundle.json'; $pin = Join-Path $Folder 'odcisk.txt'
$files = @($pfx, $bundle, $pin)
if (Test-Path $Folder) {
    if (@($files | Where-Object { Test-Path $_ }).Count -ne 3) {
        Write-Host "Folder $Folder istnieje, ale jest niekompletny. Nie tworzę drugiego klucza. Odzyskaj kopię." -ForegroundColor Red; exit 1
    }
    Write-Host 'Klucz już istnieje. Używam go, nie tworzę nowego.'
} else {
    $bytes = New-Object byte[] 24
    $random = [Security.Cryptography.RandomNumberGenerator]::Create(); $random.GetBytes($bytes); $random.Dispose()
    $password = -join ($bytes | ForEach-Object { $_.ToString('x2') })
    $secure = ConvertTo-SecureString $password -AsPlainText -Force
    $cert = New-SelfSignedCertificate -Type Custom -Subject 'CN=MEK Android, O=MEK' -FriendlyName 'mek' -KeyAlgorithm RSA -KeyLength 3072 `
        -HashAlgorithm SHA256 -KeyExportPolicy Exportable -KeyUsage DigitalSignature -NotAfter (Get-Date).AddYears(40) -CertStoreLocation 'Cert:\CurrentUser\My'
    $work = "$Folder.tmp"
    if (Test-Path $work) { Remove-Item $work -Recurse -Force }
    try {
        New-Item -ItemType Directory $work | Out-Null
        & icacls $work /inheritance:r /grant:r "$([Security.Principal.WindowsIdentity]::GetCurrent().Name):(OI)(CI)F" | Out-Null
        $options = @{ Cert = $cert; FilePath = (Join-Path $work 'mek.pfx'); Password = $secure }
        if ((Get-Command Export-PfxCertificate).Parameters.ContainsKey('CryptoAlgorithmOption')) { $options.CryptoAlgorithmOption = 'AES256_SHA256' }
        Export-PfxCertificate @options | Out-Null
        $sha = [Security.Cryptography.SHA256]::Create()
        $print = -join ($sha.ComputeHash($cert.RawData) | ForEach-Object { $_.ToString('x2') })
        $store = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Join-Path $work 'mek.pfx')))
        $json = ConvertTo-Json -Compress ([ordered]@{ keystore = $store; password = $password; certificateSha256 = $print })
        [IO.File]::WriteAllText((Join-Path $work 'bundle.json'), $json)
        [IO.File]::WriteAllText((Join-Path $work 'odcisk.txt'), $print)
        Move-Item $work $Folder
    } finally {
        Remove-Item "Cert:\CurrentUser\My\$($cert.Thumbprint)" -DeleteKey
        if (Test-Path $work) { Remove-Item $work -Recurse -Force }
    }
}
Write-Host ''
Write-Host "Klucz jest w folderze: $Folder" -ForegroundColor Green
Write-Host "Odcisk (publiczny): $(Get-Content $pin)"
Write-Host 'Skopiuj cały ten folder na pendrive. Bez niego nie wydasz aktualizacji. Nikomu go nie wysyłaj, także do czatu.' -ForegroundColor Yellow
if ($BezOkien) { exit 0 }
Set-Clipboard -Value (Get-Content $bundle -Raw)
Write-Host ''
Write-Host 'Otwieram GitHuba. W polu Name wpisz: MEK_SIGNING_BUNDLE' -ForegroundColor Cyan
Write-Host 'W polu Secret wciśnij Ctrl+V, potem kliknij Add secret.' -ForegroundColor Cyan
Start-Process 'https://github.com/koszTV/MEk/settings/secrets/actions/new'
Read-Host 'Gdy dodasz sekret, wciśnij tu Enter (wyczyszczę schowek)' | Out-Null
Set-Clipboard -Value ' '
Write-Host 'Gotowe. Jeśli masz historię schowka (Win+V), usuń z niej też ten wpis.'
