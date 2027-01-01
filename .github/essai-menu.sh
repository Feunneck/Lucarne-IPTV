# Le ménage, sur une vraie télé Android (émulée)
n=0; photo() { n=$((n+1)); timeout 20 adb exec-out screencap -p > photos/$(printf %02d $n)-$1.png; }
voir() { timeout 25 adb shell uiautomator dump /sdcard/v.xml > /dev/null 2>&1; adb shell cat /sdcard/v.xml; }
clic() { voir | tr '>' '\n' | grep -m1 -E "(text|content-desc)=\"$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | { read a b c d; echo "clic $1 : $a $b $c $d"; [ -n "$a" ] && adb shell input tap $(((a+c)/2)) $(((b+d)/2)); }; }
mots() { voir | grep -o -E '(text|content-desc)="[^"]{2,}"' | head -${1:-40}; }
P=io.lucarne.menu
echo "port :"; adb shell 'getprop ro.adb.secure; getprop service.adb.tcp.port; getprop ro.product.model; (ss -ltn || netstat -ltn) 2>/dev/null | head'
timeout 120 adb install menu.apk; adb shell am start -n $P/.AccueilActivity; sleep 12; photo accueil; mots 20
clic "Réglages du menu"; sleep 3; photo reglages; clic "Ménage"; sleep 8; photo menage-1; mots 30
if ! adb shell 'toybox nc -w 2 127.0.0.1 5555 < /dev/null; echo $?' | grep -q '^0'; then echo "== j'ouvre le port"; adb tcpip 5555; sleep 8; adb connect localhost:5555; adb devices; clic "Réessayer"; sleep 8; photo menage-2; mots 30; fi
clic "(Always allow|Toujours autoriser)"; sleep 1; photo accord; clic "(Allow|ALLOW|OK|Autoriser)\""; sleep 15; photo menage-3; mots 60
adb shell pm list packages -d | sort > avant.txt; wc -l avant.txt
clic "Couper l"; sleep 4; photo coupe; for i in $(seq 1 20); do sleep 4; voir | grep -q "Redémarrer la télé" && break; done; photo fini; mots 50
echo "== coupées"; adb shell pm list packages -d | sort > apres.txt; diff avant.txt apres.txt
clic "Bouton Accueil"; sleep 6; adb shell settings get secure enabled_accessibility_services; clic "Animations"; sleep 5; adb shell settings get global animator_duration_scale; clic "Écran de veille"; sleep 5; adb shell settings get secure screensaver_components
clic "Bloquer pubs"; sleep 12; photo dns; adb shell 'settings get global private_dns_mode; settings get global private_dns_specifier'; mots 8; clic "Bloquer pubs"; sleep 9; adb shell 'settings get global private_dns_mode; settings get global private_dns_specifier'
clic "Vider les"; sleep 15; photo caches; mots 8
echo "== filet : 65 s plus tard, les confirmées restent coupées ?"; sleep 30; adb shell pm list packages -d | sort | diff apres.txt - && echo "filet tranquille"
echo "== filet : sans confirmation, l'appli revient ?"; X=$(diff avant.txt apres.txt | grep -m1 '>' | sed 's/> package://' | tr -d '\r'); [ -n "$X" ] && { adb shell "setsid sh -c 'sleep 12; [ -f /data/local/tmp/non ] || pm enable --user 0 $X' >/dev/null 2>&1 </dev/null &"; sleep 16; adb shell pm list packages -d | grep -q "$X" && echo "RATÉ $X" || echo "revenue $X"; adb shell pm disable-user --user 0 $X; }
clic "Tout remettre"; sleep 25; photo remis; adb shell pm list packages -d | sort | diff avant.txt - && echo "tout est comme avant"
adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 2; photo retour
adb shell input keyevent KEYCODE_HOME; sleep 5; adb shell dumpsys activity activities | grep -m2 -i "ResumedActivity"; photo accueil-bouton
