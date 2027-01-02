# Le menu et son ménage, sur une vraie télé Android (émulée). Chaque étape est vérifiée ; une seule ratée et l'essai échoue.
export ANDROID_SERIAL=emulator-5554
n=0; rates=0; P=io.lucarne.menu
photo() { n=$((n+1)); timeout 20 adb exec-out screencap -p > photos/$(printf %02d $n)-$1.png; }
voir() { adb shell rm -f /sdcard/v.xml; for i in 1 2 3 4 5; do R=$(timeout 40 adb shell uiautomator dump /sdcard/v.xml 2>&1); echo "$R" | grep -q "dumped" && break; echo "   écran illisible : $R" >&2; sleep 4; done; adb shell cat /sdcard/v.xml; }
mots() { voir | grep -o -E '(text|content-desc)="[^"]{2,}"' | head -${1:-40}; }
a_lecran() { voir | grep -q -E "$1"; }
absent() { ! a_lecran "$1"; }
attendre() { for i in $(seq 1 ${2:-10}); do a_lecran "$1" && return 0; sleep 2; done; return 1; }
centre() { L=$(voir | tr '>' '\n' | grep -m1 -E "(text|content-desc)=\"$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/'); [ -z "$L" ] && { echo "   introuvable : $1" >&2; return 1; }; set -- $L; echo $((($1+$3)/2)) $((($2+$4)/2)); }
clic() { L=$(centre "$1") || return 1; adb shell input tap $L; }
k() { for t in "$@"; do adb shell input keyevent $t; sleep 0.7; done; }
# La touche Menu ouvre le même choix qu'un appui long, que « input » ne sait pas tenir assez longtemps.
long() { k 82; sleep 2; }
chez() { adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $P/.AccueilActivity > /dev/null; sleep 4; }
off() { adb shell pm list packages -d | tr -d '\r' | sort; }
foyer() { voir | tr '>' '\n' | grep 'focused="true"' | tail -1; }
foyer_sur() { foyer | grep -q -E "$1"; }
ordre() { voir | grep -o -E 'content-desc="(YouTube|YouTube Music|Live TV|Play Store|Play Games|Settings)"' | tr '\n' ' '; }
ok() { Q="$1"; shift; if "$@"; then echo "OK    $Q"; else echo "RATÉ  $Q"; rates=$((rates+1)); photo rate; mots 25; fi; }
accord() { if a_lecran "Allow|Autoriser"; then clic "(Always allow|Toujours autoriser)"; sleep 1; clic "(Allow|ALLOW|OK|Autoriser)\""; sleep 10; fi; }
menage() { chez; clic "Réglages\""; sleep 2; clic "Ménage"; sleep 7; accord; attendre "Plus vive" 15; }
premiere() { adb shell dumpsys activity activities | grep -m1 -i ResumedActivity | grep -q $P; }

garde_seule() {
  adb shell settings put secure enabled_accessibility_services $P/$P.GardeAccueil; adb shell settings put secure accessibility_enabled 1; sleep 5
  for i in 1 2 3 4 5; do adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 5; adb logcat -c; adb shell input keyevent 3; for s in 1 2 3 4 5 6 7 8; do sleep 1; premiere && break; done
    echo "essai $i : ${s}s"; photo garde$i; ok "le bouton Accueil ouvre le menu ($i)" premiere; adb logcat -d -b all | grep -aE "START u0|Background activity|BAL|app switch|am_resume|wm_resume|wm_on_resume|GardeAccueil|Displayed" | tail -25; done
  echo "== minuterie"; chez; adb shell dumpsys activity services $P | grep -E "ServiceRecord|startRequested" | head; exit $rates; }
timeout 120 adb install menu.apk; adb shell am start -n $P/.AccueilActivity; sleep 12; photo accueil; [ -n "$GARDE" ] && garde_seule
ok "au premier démarrage, le choix est sur une appli" foyer_sur "YouTube|Play|Live"
k 20; sleep 1; photo films; k 20; sleep 1; photo twitch; k 19 19; sleep 1; photo remonte
ok "remonter ramène aux applis" foyer_sur "YouTube|Toutes"
echo "== ajouter et déplacer"; clic "Toutes les applis"; sleep 2; k 22; long; photo long; clic "Mettre à l'accueil"; sleep 2; k 22 22 22 22; long; photo long2; clic "Mettre à l'accueil"; sleep 2; chez; photo trois; A=$(ordre); echo "$A"
long; photo appui-long; clic "Déplacer"; sleep 2; photo en-main; k 20 19 22 22; photo deplacee; k 23; sleep 2; B=$(ordre); echo "$B"
ok "l'appli a changé de place" test "$A" != "$B"; ok "OK l'a posée sans l'ouvrir" premiere
echo "== volet"; chez; clic "Réglages\""; sleep 2; photo volet; ok "volet ouvert" a_lecran "Éteindre dans"; clic "Éteindre dans"; sleep 2; ok "sans la garde, pas de minuterie" absent "Dans 15"
clic "Réglages\""; sleep 2; clic "Ménage"; sleep 8; a_lecran "Allow|Autoriser|Plus vive" || { adb tcpip 5555; sleep 8; timeout 60 adb wait-for-device; clic "Réessayer"; sleep 8; }; accord; attendre "Plus vive" 20; photo menage; mots 60; ok "la liste du ménage" a_lecran "Couper l"; [ $rates -gt 2 ] && { echo "== trop tôt raté"; exit 9; }
off > avant.txt; clic "Couper l"; attendre "Redémarrer la télé" 40; photo fini; off > apres.txt; diff avant.txt apres.txt; ok "des applis sont coupées" sh -c "! cmp -s avant.txt apres.txt"
echo "== appuis rapprochés"; A=$(adb shell settings get global animator_duration_scale); L=$(centre "Animations"); adb shell "input tap $L; input tap $L; input tap $L"; sleep 8; photo rapides; B=$(adb shell settings get global animator_duration_scale); echo "$A -> $B"
case "$B" in 0.5*) R=Oui;; *) R=Non;; esac; ok "aucun appui perdu" a_lecran "Animations deux fois plus courtes, $R"; ok "trois appuis ont changé le réglage" test "$A" != "$B"
for i in $(seq 1 10); do adb shell input keyevent 19; done; sleep 1
G0=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r'); clic "Bouton Accueil"; sleep 9; ok "garde active" sh -c "adb shell settings get secure enabled_accessibility_services | grep -q $P"
# Quand la garde tourne seule, le menu ne décrit plus l'écran (il va plus vite) : on la coupe pour lire, on la remet pour ce qui dépend d'elle.
G=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r'); garde() { if [ "$1" = oui ]; then adb shell settings put secure enabled_accessibility_services "$G"; else adb shell settings put secure enabled_accessibility_services "''"; fi; sleep 4; }
echo "== Retour annule le redémarrage"; garde non; D=$(adb shell cat /proc/sys/kernel/random/boot_id); menage; ok "on peut redémarrer" a_lecran "Redémarrer la télé"; clic "Redémarrer la télé"; sleep 1; k 4; photo attend; sleep 32
ok "pas de redémarrage après Retour" test "$D" = "$(adb shell cat /proc/sys/kernel/random/boot_id)"; menage; photo annule; ok "on peut redémarrer plus tard" a_lecran "Redémarrer la télé"
echo "== redémarrer"; L=$(centre "Redémarrer la télé"); garde oui; adb shell input tap $L; sleep 50; timeout 200 adb wait-for-device; timeout 300 sh -c 'until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 3; done'; sleep 75
ok "la télé a redémarré" test "$D" != "$(adb shell cat /proc/sys/kernel/random/boot_id)"; photo demarre; ok "le menu s'ouvre au démarrage" premiere; off > demarre.txt; ok "le ménage a tenu" cmp apres.txt demarre.txt
echo "== une mise à jour rallume deux applis"; garde non; for x in $(diff avant.txt apres.txt | grep '>' | sed 's/> package://' | head -2); do adb shell pm enable $x; done
menage; photo revenues; ok "applis revenues signalées" a_lecran "sont revenues"; clic "Couper l"; attendre "Redémarrer la télé" 30; off > re.txt; ok "recoupées" cmp apres.txt re.txt
# Sur cette télé il n'y a aucune appli ajoutée à la main : rien à mettre au repos.
echo "== au repos"; for i in $(seq 1 45); do adb shell input keyevent 20; done; sleep 1; photo bas; A=$(adb shell cmd appops query-op --user 0 RUN_ANY_IN_BACKGROUND ignore); k 23; sleep 5; photo repos; B=$(adb shell cmd appops query-op --user 0 RUN_ANY_IN_BACKGROUND ignore); echo "$A -> $B"; a_lecran "au repos|Au repos" && ok "une appli au repos" test "$A" != "$B"; k 23; sleep 5
for i in $(seq 1 45); do adb shell input keyevent 19; done; sleep 1; clic "Tout remettre"; sleep 4; attendre "comme avant" 20; photo remis; off > fin.txt; ok "tout est comme avant" cmp avant.txt fin.txt
k 4; sleep 2; ok "Retour ramène à l'accueil" a_lecran "Nouveautés films"; R=$(centre "Réglages\""); clic "Réglages\""; sleep 2; E=$(centre "Éteindre dans"); k 4
echo "== la garde"; garde oui; adb shell am start -a android.settings.SETTINGS; sleep 4; k 3; sleep 4; photo bouton-accueil
# Le tutoriel de Google ne se montre qu'une fois, par-dessus tout : un deuxième appui et c'est réglé.
premiere || { k 4 3; sleep 4; }; ok "le bouton Accueil ouvre le menu" premiere
adb shell dumpsys meminfo $P | grep -E "TOTAL PSS|TOTAL:"; adb shell dumpsys gfxinfo $P | grep -E "Total frames|Janky|90th"
echo "== minuterie"; adb shell svc power stayon false; chez; adb shell input tap $R; sleep 2; adb shell input tap $E; sleep 2; photo minuterie; k 23 23; T=$(date +%s); sleep 2; photo reglee
echo "== le menu relancé garde la minuterie"; adb shell am crash $P; sleep 15; chez; adb shell input tap $R; sleep 2; photo relance; k 4
reveil() { adb shell dumpsys power | grep -m1 mWakefulness= | grep -q Awake; }
while [ $(( $(date +%s) - T )) -lt 850 ]; do sleep 10; [ $(( $(date +%s) - T )) -lt 800 ] && adb shell input keyevent 20; done; photo avertit; ok "encore allumée juste avant l'heure" reveil
sleep 65; dormir() { ! reveil; }; ok "la télé s'est éteinte à l'heure, malgré la relance du menu" dormir
echo "== étapes ratées : $rates"; exit $rates
