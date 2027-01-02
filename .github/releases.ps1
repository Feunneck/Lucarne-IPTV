# Une release par version, avec sa note et ses fichiers. Relancé, il passe celles déjà faites et ne supprime rien.
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$depot = 'Feunneck/Lucarne-IPTV'
$brut  = "https://raw.githubusercontent.com/$depot"

# tag ; avant (ancien numéro, quand tout n'avait pas encore le même) ; commit du code ; début du titre dans NOUVEAUTES.md ; fichiers (commit/nom)
$versions = @(
    @{ tag = 'v0.1'; avant = 'v1.0'; commit = 'a98531f6abb4f61fb259a77f6d8c8f1680e46d02'; titre = '0.1,'; fichiers = @() },
    @{ tag = 'v0.2'; avant = 'v2.0'; commit = 'b8d667cabf0132ecbf2b98a281efa584ca8d4c6b'; titre = '0.2,'; fichiers = @('180b64e7d47a5d254e0d10339b430f64631894e4/Lucarne-TV.apk') },
    @{ tag = 'v0.3'; avant = 'v2.1'; commit = '5ad8bbfe91bd9a5a88963a67c9fd146961861dcd'; titre = '0.3,'; fichiers = @('da07564ad859606e6cc4f6316b36b1bbf54909fa/Lucarne-TV.apk') },
    @{ tag = 'v0.4'; avant = 'tele-2.2'; commit = '4a8f62699d680e207c81aba46274e880a4ed4bc4'; titre = '0.4,'; fichiers = @('98bda9d25a6edba86eeccdf0e252ffce62b35374/Lucarne-GoogleTV.apk', '98bda9d25a6edba86eeccdf0e252ffce62b35374/Lucarne-SHIELD.apk', '98bda9d25a6edba86eeccdf0e252ffce62b35374/Lucarne-Menu.apk') },
    @{ tag = 'v0.5'; avant = 'tele-2.3'; commit = '60a877cd9cb1c968bf6b715843c85f83d8aeda4f'; titre = '0.5,'; fichiers = @('9b2d8b1b30575370a180829eb76a635e02c3b63e/Lucarne-GoogleTV.apk', '9b2d8b1b30575370a180829eb76a635e02c3b63e/Lucarne-SHIELD.apk') },
    @{ tag = 'v0.6'; avant = 'iphone-2.2'; commit = '7a9d3d0cf3a88b703bd2366ae53b9f1f4d2cbc74'; titre = '0.6,'; fichiers = @() },
    @{ tag = 'v0.7'; avant = 'tele-2.4'; commit = '068865f40aae6966da29dc18732bf55423946c36'; titre = '0.7,'; fichiers = @('1e641d9b2eaf357823bf5dbdc2851d83e3065102/Lucarne-GoogleTV.apk', '1e641d9b2eaf357823bf5dbdc2851d83e3065102/Lucarne-SHIELD.apk') },
    @{ tag = 'v0.8'; avant = 'tele-2.5'; commit = 'ad37867b15b0e5b1215aaae475eaa181e62e790b'; titre = '0.8,'; fichiers = @('d087054c12fe8c44edca7b764b38aafb77708bb5/Lucarne-GoogleTV.apk', 'd087054c12fe8c44edca7b764b38aafb77708bb5/Lucarne-SHIELD.apk') },
    @{ tag = 'v0.9'; avant = 'tele-2.6'; commit = 'a8cd11d73838cc75b2c9f6516e1505e47c1cdc96'; titre = '0.9,'; fichiers = @('9bcbc7355d4495ac0a5e7e28cf3ffb54b3586643/Lucarne-GoogleTV.apk', '9bcbc7355d4495ac0a5e7e28cf3ffb54b3586643/Lucarne-SHIELD.apk') },
    @{ tag = 'v0.10'; avant = 'v2.7'; commit = 'a3c189fe1ac6df0d39d82f0ec70cdb2b5974647e'; titre = '0.10,'; fichiers = @('e1336cc17489678fc6b9572e03cf53441583aef8/Lucarne-GoogleTV.apk', 'e1336cc17489678fc6b9572e03cf53441583aef8/Lucarne-SHIELD.apk', '51bb1f67c5325a533daae94f967a0238789b74d9/Lucarne.ipa') },
    @{ tag = 'v0.11'; avant = 'v2.8'; commit = '0d9080f13ba26515edb27b99303f966904546d9a'; titre = '0.11,'; fichiers = @('9a33e870ee65ab6b07131b0ac5d1e5dbdc66c173/Lucarne-GoogleTV.apk', '9a33e870ee65ab6b07131b0ac5d1e5dbdc66c173/Lucarne-SHIELD.apk', '9a33e870ee65ab6b07131b0ac5d1e5dbdc66c173/Lucarne-FreeboxPop.apk', '9a33e870ee65ab6b07131b0ac5d1e5dbdc66c173/Lucarne-Fold.apk', '9a33e870ee65ab6b07131b0ac5d1e5dbdc66c173/Lucarne-Menu.apk', 'e0cf973bffcb7d9a3f4faaedbb2cd6043f935b8e/Lucarne.ipa') },
    @{ tag = 'v0.12'; avant = 'fold-2.9'; commit = 'c86c62eaf50728f573648c6e1f0d1db1a84c8ee9'; titre = '0.12,'; fichiers = @('34290ca49c94a8566bd09dfb517b590a58cf5beb/Lucarne-Fold.apk') },
    @{ tag = 'v0.13'; avant = 'fold-2.9.1'; commit = 'c5e14bfd6f9dc7984e6b7e65e0378ff26123d979'; titre = '0.13,'; fichiers = @('4e196e616170a1d813aae4c384853e7f251bf0d0/Lucarne-Fold.apk') },
    @{ tag = 'v0.14'; avant = 'v2.10'; commit = '23258fb9d65c38bfdb57579fcc3f38aeedabedf1'; titre = '0.14,'; fichiers = @('6c9dbeb3834e8c73a8f817742e620beceffd5997/Lucarne-Fold.apk', '5ad28b6987240f039ca99fc8788b825011d8f7ab/Lucarne.ipa') },
    @{ tag = 'v0.15'; avant = 'v3.0'; commit = '0353aee1954550ed1dcb14d970d289fabbb8ec79'; titre = '0.15,'; fichiers = @('d3db89c689cad09fd803d28046be800f9ad654f1/Lucarne-GoogleTV.apk', 'd3db89c689cad09fd803d28046be800f9ad654f1/Lucarne-SHIELD.apk', 'd3db89c689cad09fd803d28046be800f9ad654f1/Lucarne-FreeboxPop.apk', 'd3db89c689cad09fd803d28046be800f9ad654f1/Lucarne-Fold.apk', 'd3db89c689cad09fd803d28046be800f9ad654f1/Lucarne-Menu.apk', '0075361e4b4cadd012fd80c43e75d89afbec7f2a/Lucarne.ipa') },
    @{ tag = 'v0.16'; avant = 'fold-3.0.1'; commit = '6130ea3d86d478e67f94b9480810faa8992ed4ea'; titre = '0.16,'; fichiers = @('e2dbb25391fa92feed602276fba3f86f60f87cd0/Lucarne-Fold.apk') },
    @{ tag = 'v0.17'; avant = 'windows-3.0'; commit = '513a936'; titre = '0.17,'; fichiers = @('aa46f922e77ad90dcaab976dc046cf340107f77a/Lucarne-Windows.exe') },
    @{ tag = 'v0.18'; avant = 'menu-2.0'; commit = '3326819a1f20f6ff1a64b290c578252c58083fc2'; titre = '0.18,'; fichiers = @('1fb267508efb760a1ff06d36b1f955f47a2515c3/Lucarne-Menu.apk') },
    @{ tag = 'v1.0'; commit = '0693ec3c7180eb7a6eae857ede87af5ddc5b14be'; titre = '1.0 '; fichiers = @('d16734cd0bc4bf13dd9931be4cd92b3f76d41507/Lucarne-GoogleTV.apk', 'd16734cd0bc4bf13dd9931be4cd92b3f76d41507/Lucarne-SHIELD.apk', 'd16734cd0bc4bf13dd9931be4cd92b3f76d41507/Lucarne-FreeboxPop.apk', 'd16734cd0bc4bf13dd9931be4cd92b3f76d41507/Lucarne-Fold.apk', 'd16734cd0bc4bf13dd9931be4cd92b3f76d41507/Lucarne-Menu.apk', 'd16734cd0bc4bf13dd9931be4cd92b3f76d41507/Lucarne-Windows.exe', '7fa60a440e8f9608a2a76a3ccfefa386ec8886a4/Lucarne.ipa'); derniere = $true }
)

$dossier = Join-Path ([IO.Path]::GetTempPath()) ('lucarne-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory $dossier | Out-Null
$web = New-Object Net.WebClient
$web.Encoding = [Text.Encoding]::UTF8
$nouveautes = $web.DownloadString("$brut/main/NOUVEAUTES.md") -replace "`r", ''
$faites = @(gh release list --repo $depot --limit 100 --json tagName --jq '.[].tagName')
if ($LASTEXITCODE -ne 0) { throw 'Impossible de lire les releases du dépôt.' }
$rates = 0

# Les releases d'avant la 1.0 changent de numéro : même contenu, mêmes fichiers. L'ancienne étiquette « v1.0 » doit partir en premier.
foreach ($v in $versions) {
    if (-not $v.avant -or $faites -notcontains $v.avant -or $faites -contains $v.tag) { continue }
    if ($v.avant -eq 'v1.0' -and $faites -contains 'v0.1') { continue }
    $m = [regex]::Match($nouveautes, '(?m)^## (' + [regex]::Escape($v.titre) + '[^\n]*)$')
    $titre = ($m.Groups[1].Value -replace '\s*\([^)]*\)\s*$', '').Trim()
    $commit = gh api "repos/$depot/commits/$($v.avant)" --jq .sha
    gh release edit $v.avant --repo $depot --tag $v.tag --target $commit --title $titre --latest=false
    # même limite que plus bas : sans droit sur un ancien code, l'étiquette va sur la version actuelle
    if ($LASTEXITCODE -ne 0) { gh release edit $v.avant --repo $depot --tag $v.tag --target main --title $titre --latest=false }
    if ($LASTEXITCODE -ne 0) { $rates++; Write-Host "$($v.avant) : pas renommée" -ForegroundColor Red; continue }
    gh api -X DELETE "repos/$depot/git/refs/tags/$($v.avant)" | Out-Null
    $faites = @($faites | Where-Object { $_ -ne $v.avant }) + $v.tag
    Write-Host "$($v.avant) devient $($v.tag)" -ForegroundColor Green
}

foreach ($v in $versions) {
    if ($faites -contains $v.tag) { Write-Host "$($v.tag) : déjà en ligne"; continue }
    try {
        $m = [regex]::Match($nouveautes, '(?ms)^## (' + [regex]::Escape($v.titre) + '[^\n]*)\n(.*?)(?=^## |\z)')
        if (-not $m.Success) { throw "note introuvable dans NOUVEAUTES.md" }
        $titre = ($m.Groups[1].Value -replace '\s*\([^)]*\)\s*$', '').Trim()
        # les liens « Google TV · SHIELD » sont inutiles ici : les fichiers sont joints
        $texte = ($m.Groups[2].Value -replace '(?m)^\[[^\]]+\]\(https://github\.com/[^\n]*\n', '').Trim()
        $ici = Join-Path $dossier $v.tag
        New-Item -ItemType Directory $ici | Out-Null
        $note = Join-Path $ici 'note.md'
        [IO.File]::WriteAllText($note, $texte, (New-Object Text.UTF8Encoding $false))
        $joints = @()
        foreach ($f in $v.fichiers) {
            $cible = Join-Path $ici (Split-Path $f -Leaf)
            try { $web.DownloadFile("$brut/$f", $cible) }
            catch { if ($f -like '*.ipa') { Write-Host "$($v.tag) : ancien IPA plus en ligne, note seule" -ForegroundColor Yellow; continue } else { throw } }
            if ((Get-Item $cible).Length -lt 1MB) { throw "fichier incomplet : $f" }
            $joints += $cible
        }
        $options = @('release', 'create', $v.tag, '--repo', $depot, '--target', $v.commit, '--title', $titre, '--notes-file', $note)
        if ($v.derniere) { $options += '--latest' } else { $options += '--latest=false' }
        gh @options @joints
        if ($LASTEXITCODE -ne 0) {
            # Le jeton d'Actions ne peut pas étiqueter un ancien code dont les fichiers d'automatisation ont changé depuis : l'étiquette va alors sur la version actuelle.
            $i = [array]::IndexOf($options, '--target'); $sans = $options[0..($i - 1)] + $options[($i + 2)..($options.Count - 1)]
            gh @sans @joints
            if ($LASTEXITCODE -ne 0) { throw 'GitHub a refusé la création' }
        }
        Write-Host "$($v.tag) : créée ($($joints.Count) fichier(s))" -ForegroundColor Green
    } catch { $rates++; Write-Host "$($v.tag) : $($_.Exception.Message)" -ForegroundColor Red }
}
Remove-Item $dossier -Recurse -Force
if ($rates) { Write-Host "$rates release(s) à refaire : relance le script." -ForegroundColor Yellow; exit 1 }
Write-Host "Terminé : https://github.com/$depot/releases"
