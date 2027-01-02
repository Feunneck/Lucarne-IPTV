# Le menu et son ménage, sur une vraie télé Android (émulée)
n=0; photo() { n=$((n+1)); timeout 20 adb exec-out screencap -p > photos/$(printf %02d $n)-$1.png; }
voir() { timeout 25 adb shell uiautomator dump /sdcard/v.xml > /dev/null 2>&1; adb shell cat /sdcard/v.xml; }
clic() { voir | tr '>' '\n' | grep -m1 -E "(text|content-desc)=\"$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | { read a b c d; echo "clic $1 : $a $b $c $d"; [ -n "$a" ] && adb shell input tap $(((a+c)/2)) $(((b+d)/2)); }; }
mots() { voir | grep -o -E '(text|content-desc)="[^"]{2,}"' | head -${1:-40}; }
k() { for t in "$@"; do adb shell input keyevent $t; sleep 0.7; done; }
off() { adb shell pm list packages -d | tr -d '\r' | sort; }
port() { adb tcpip 5555; sleep 8; adb connect localhost:5555 > /dev/null; adb devices; }
accord() { clic "(Always allow|Toujours autoriser)"; sleep 1; clic "(Allow|ALLOW|OK|Autoriser)\""; sleep 15; }
P=io.lucarne.menu
timeout 120 adb install menu.apk; adb shell am start -n $P/.AccueilActivity; sleep 12; photo accueil; mots 14
echo "== touches"; k 22 22; photo droite; k 20; sleep 1; photo films; k 20; sleep 1; photo twitch; k 19 19; sleep 1; photo remonte; k 19; sleep 1; photo haut; k 20
echo "== déplacer"; mots 8; adb shell input keyevent --longpress 23; sleep 2; photo appui-long; mots 8; clic "Déplacer"; sleep 2; photo en-main; k 21 22 22; photo deplacee; k 23; sleep 1; mots 8
echo "== volet"; clic "Réglages"; sleep 2; photo volet; mots 16; clic "Éteindre dans"; sleep 2; photo eteindre-non
clic "Réglages"; sleep 2; clic "Ménage"; sleep 8; if ! voir | grep -q -E "Allow|Autoriser|Couper"; then port; clic "Réessayer"; sleep 8; fi; accord; photo menage; mots 60
off > avant.txt; clic "Couper l"; for i in $(seq 1 25); do sleep 4; voir | grep -q "Redémarrer la télé" && break; done; photo fini; mots 30; off > apres.txt; echo "== coupées"; diff avant.txt apres.txt
clic "Bouton Accueil"; sleep 7; adb shell settings get secure enabled_accessibility_services
echo "== redémarrer : attend-il ? le ménage tient-il ?"; clic "Redémarrer la télé"; sleep 4; photo attend; mots 6; T=$(date +%s); timeout 90 sh -c 'while adb shell true 2>/dev/null; do sleep 1; done'; echo "coupé après $(( $(date +%s) - T + 4 )) s"
timeout 200 adb wait-for-device; timeout 300 sh -c 'until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 3; done'; sleep 30; photo demarre; adb shell dumpsys activity activities | grep -m1 -i ResumedActivity
off | diff apres.txt - && echo "le ménage a tenu"
echo "== minuterie (15 min)"; adb shell am start -n $P/.AccueilActivity; sleep 6; clic "Réglages"; sleep 2; clic "Éteindre dans"; sleep 2; photo minuterie; clic "Dans 15"; D=$(date +%s); sleep 3
echo "== une mise à jour rallume deux applis"; X=$(diff avant.txt apres.txt | grep '>' | sed 's/> package://' | head -2); for x in $X; do adb shell pm enable $x; done; port
clic "Réglages"; sleep 2; mots 6; clic "Ménage"; sleep 10; accord; photo revenues; mots 14; clic "Couper l"; sleep 25; off | diff apres.txt - && echo "recoupées"
echo "== repos des applis"; for i in $(seq 1 45); do adb shell input keyevent 20; done; sleep 1; photo bas; mots 30
for i in $(seq 1 45); do adb shell input keyevent 19; done; clic "Tout remettre"; sleep 30; photo remis; off | diff avant.txt - && echo "tout est comme avant"
k 4; sleep 3; photo retour; k 3; sleep 4; adb shell dumpsys activity activities | grep -m1 -i ResumedActivity; photo bouton-accueil
adb shell dumpsys meminfo $P | grep -E "TOTAL PSS|TOTAL:" ; adb shell dumpsys gfxinfo $P | grep -E "Total frames|Janky|90th"
while [ $(( $(date +%s) - D )) -lt 858 ]; do sleep 5; done; photo avertit; mots 10; adb shell dumpsys power | grep -m1 mWakefulness=; sleep 50; adb shell dumpsys power | grep -m1 mWakefulness=
