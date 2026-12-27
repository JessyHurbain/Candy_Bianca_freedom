# Candy Bianca — application Android native (Kotlin)

Application autonome pour piloter une Candy Bianca (Simply-Fi) depuis un téléphone ou une tablette
Android, **sans serveur** : le téléphone parle directement à la machine sur le réseau local
(`http-read.json` / `http-write.json`). Cette application est indépendante de la version web
Python d'origine.

**Fonctions clés** : état du cycle en direct, lancement de 8 programmes avec réglages
(température, essorage, salissure, départ différé), favoris personnalisables, assistant d'appairage
Wi-Fi en 5 étapes, notification permanente et alertes (fin de cycle, erreur, machine injoignable,
linge oublié, entretien, surveillance arrêtée), widget d'écran d'accueil avec Pause / Arrêter /
Relancer / Lancer un favori, historique avec statistiques, guide des erreurs, guide d'installation
avec vérifications en direct, sauvegarde / restauration, verrou de l'application et clé chiffrée.

## Installer l'application

| QR code de téléchargement | Téléchargement direct |
| :---: | --- |
| <img src="docs/qr-release.png" width="170" alt="QR code vers la dernière release"> | Scannez ce QR code avec l'appareil photo du téléphone pour ouvrir la dernière release et télécharger son APK signée (`CandyBianca-<version>.apk`).<br><br>Ou touchez : [Ouvrir la dernière release](https://github.com/JessyHurbain/Candy_Bianca_freedom/releases/latest)<br>Toutes les versions : [Releases GitHub](https://github.com/JessyHurbain/Candy_Bianca_freedom/releases)<br><br>Le lien ouvre toujours la dernière release publiée (par exemple `CandyBianca-1.12.apk`). Android demande d'autoriser l'installation depuis une source inconnue. |

## Aperçu

| Accueil | Programmes et favoris |
| --- | --- |
| ![Accueil](docs/screenshots/accueil.png) | ![Programmes](docs/screenshots/programmes.png) |
| **Widget d'écran d'accueil** | **Notification permanente** |
| ![Widget](docs/screenshots/widget.png) | ![Notification](docs/screenshots/notification.png) |
| **Assistant d'appairage Wi-Fi** | **Guide d'installation et d'appairage** |
| ![Appairage](docs/screenshots/appairage.png) | ![Guide](docs/screenshots/guide.png) |
| **Réglages : connexion** | **Réglages : sécurité et sauvegarde** |
| ![Réglages](docs/screenshots/reglages.png) | ![Réglages (suite)](docs/screenshots/reglages-bas.png) |

Captures réelles prises sur un Redmi 9A (Android 14) : l'adresse IP, le nom du Wi-Fi et la clé
machine sont masqués.

## Fonctions

- **Accueil** : état de la machine (anneau + temps restant + fin estimée), étapes du cycle,
  chips programme / température / essorage / salissure, boutons Démarrer / Pause / Arrêter,
  lancement rapide du dernier cycle, favoris personnalisables (jusqu'à 6), diagnostic rapide
  (IP, ping, dernier cycle).
- **Programmes** : les 8 programmes lançables (sélecteur + code `PrCode` relevés sur la Bianca),
  recherche, favoris, réglages température / essorage / niveau de salissure / départ différé
  (pas de 30 min, max 23 h 30) et bouton de lancement.
- **Historique** : statistiques du mois, liste des cycles (Terminé / Interrompu / Erreur),
  export JSON ou CSV (partage Android), JSON brut décodé, effacement.
- **Guide des erreurs et entretien** (bouton dans ⚙, et bannière d'erreur de l'accueil touchable) :
  pour chaque code d'erreur E1 à E9, la cause probable et les gestes à faire ; la section entretien
  affiche le compteur de cycles (sur 30), les étapes de nettoyage du filtre et de l'auto-nettoyage,
  et un bouton « Entretien fait » qui remet le compteur à zéro.
- **Réglages** (roue ⚙) : IP de la machine (vide par défaut ; à saisir ou à trouver par le scan réseau),
  port (80), clé `CANDY_KEY` (vide par défaut ; à saisir si la machine chiffre ses réponses),
  unité de `RemTime` (secondes / minutes),
  **Rechercher la machine sur le réseau**
  (scan du /24 du téléphone et de celui de la passerelle) et **Appairer ma machine au Wi-Fi**.
- **Sécurité** :
  - **clé masquée** dans ⚙ (champ mot de passe, bouton « Afficher / Masquer » pour la voir) ;
  - **stockage chiffré** : la clé machine est chiffrée en AES-GCM avec Android Keystore (la clé de
    chiffrement reste dans le magasin sécurisé du téléphone). Une ancienne clé en clair est migrée
    automatiquement à la première lecture ; si le chiffrement échoue, l'application reste fonctionnelle ;
  - **journal d'appairage** : la nouvelle clé machine et le mot de passe Wi-Fi sont masqués ;
  - **verrou de l'application** : case « Verrouiller l'application » dans ⚙. À l'ouverture et à chaque
    retour dans l'application, elle demande le déverrouillage : écran de verrouillage du téléphone
    (code, schéma, mot de passe ou empreinte) s'il existe, sinon un code d'application de 4 à 6 chiffres.
    Le code est stocké haché (PBKDF2-SHA256 avec sel), jamais en clair. « Définir / modifier le code de
    l'application » permet d'en choisir un à tout moment. Annuler le déverrouillage ferme l'application.
- **Assistant d'appairage Wi-Fi** en 5 étapes (même protocole que la version web d'origine) :
  1. **Préparer la machine** : mode appairage (voyant Wi-Fi clignotant), téléphone près de la machine.
  2. **Réseau de la machine** : recherche des réseaux Wi-Fi ; les réseaux `WIFIWASHMACHINE-xxxx` sont
     mis en avant. Si aucun n'apparaît, une aide s'affiche (mode appairage, redémarrage, distance,
     localisation, autres machines) avec un bouton « Réessayer la recherche ». Saisie à la main possible.
  3. **Wi-Fi maison (2,4 GHz)** : liste des réseaux 2,4 GHz, bouton « Utiliser le Wi-Fi actuel du
     téléphone », mot de passe. **Alerte 5 GHz** : si le réseau choisi est un 5 GHz (vu par le scan ou
     Wi-Fi actuel du téléphone), un message rouge prévient que la machine n'accepte que le 2,4 GHz.
  4. **Réseau local et passerelle** : affiche le Wi-Fi, l'IP du téléphone et la passerelle (la box),
     puis « Scanner le réseau et la passerelle » cherche une machine déjà appairée sur le /24 du
     téléphone et sur celui de la passerelle.
  5. **Appairer** : récapitulatif (réseau machine, Wi-Fi maison, alerte 5 GHz éventuelle) et nouvelle clé
     machine (16 lettres a-n, pré-remplie et modifiable). « Appairer » lance la connexion au réseau
     machine ; accepter la fenêtre Android qui le propose (Android 10+ : `WifiNetworkSpecifier` ;
     Android 8-9 : ancienne API Wi-Fi).
  6. L'application envoie `NTW_MODE=3&SSID=…&PASSWORD=…&ENCRYPT_KEY=…` à `http-config.json` (chiffré avec
     les clés d'amorçage déduites du SSID machine, puis en clair si besoin), enregistre la nouvelle clé,
     libère le réseau machine (le téléphone revient sur le Wi-Fi de la maison), puis cherche la machine
     sur le réseau local (préfixe du téléphone et de la passerelle) pour régler son IP automatiquement.
  7. Vérification : l'application lit `http-read.json` avec la nouvelle clé. Si la machine répond, elle
     règle l'IP et affiche le programme et l'état lus. Sinon, l'appairage est marqué « pas encore vérifié ».
  8. **Journal** : chaque étape (réseau, passerelle, essais de configuration, réponses HTTP, recherche)
     est notée avec l'heure. Touchez « Détails du journal d'appairage » (ou « Détails du dernier
     appairage » dans ⚙) pour le lire, puis « Copier » pour le mettre dans le presse-papiers. Le mot de
     passe Wi-Fi et la clé machine sont masqués dans le journal.
  Autorisations demandées : accès Wi-Fi / état réseau (et modification de l'état réseau, sans dialogue),
  et localisation (Android ≤ 12) ou appareils à proximité (Android 13+), plus les notifications (Android 13+).
- **Notification de fin de cycle** : un service visible en arrière-plan (`CycleMonitorService`) interroge la
  machine avec une **cadence adaptative** : **toutes les 30 s** quand un cycle tourne (en cours, en pause
  ou en départ différé), **toutes les 5 min** quand elle est prête, arrêtée, terminée ou en erreur
  (la notification indique « relevé toutes les 5 min »). Hors ligne, il réessaie toutes les 30 s pour
  déclencher l'alerte, puis passe à 5 min. Au **retour du Wi-Fi** (ou de tout réseau), il reprend
  **immédiatement** sans attendre la cadence lente. Pendant un appairage, il n'interroge pas la machine.
  Quand un cycle actif passe à « terminé » ou « erreur », une notification à haute priorité s'affiche
  (avec le programme et le code d'erreur). Une notification permanente de faible priorité montre l'état
  du cycle. Il enregistre aussi le cycle (début, fin « terminé » ou « erreur ») dans l'historique,
  même si l'application est fermée. Réglage : case « Notification de fin de cycle » dans ⚙ (activée par défaut).
  **Actions directes** : la notification permanente propose **Pause** et **Arrêter** pendant un cycle
  (ou **Arrêter** seul en pause ou en départ différé). La notification « Cycle terminé » propose
  **Relancer le même cycle** (même programme, même température, même essorage, sans départ différé).
  Chaque action envoie la commande à la machine puis fait un relevé immédiat ; si elle est refusée
  (télécommande inactive, machine injoignable, cycle déjà en cours), une notification « Commande non
  envoyée » explique pourquoi.
  **Alerte machine injoignable** : si 3 relevés en arrière-plan consécutifs échouent (environ 90 s),
  une notification « Machine injoignable » s'affiche une seule fois par coupure. Elle disparaît et le
  compteur repart à zéro dès que la machine répond de nouveau.
  **Plage silencieuse** : réglable dans ⚙ (case « Plage silencieuse », de 22:00 à 07:00 par défaut ;
  toucher les heures pour les changer). Pendant cette plage, et dès que le téléphone est en mode
  **Ne pas déranger**, les alertes restent visibles mais sans son ni vibration (canal de notification
  silencieux dédié).
  **Rappel « linge oublié »** : 20 min après la fin d'un cycle, si la machine est toujours sur
  « Terminé », une notification « Linge oublié » le rappelle (une seule fois par cycle ; elle reste
  silencieuse pendant la plage silencieuse ou le mode Ne pas déranger).
  **Rappel d'entretien** : chaque cycle terminé augmente un compteur. Au 30e cycle, une notification
  « Entretien de la machine » rappelle de nettoyer le filtre de la pompe et de lancer un auto-nettoyage
  du tambour, avec un bouton « C'est fait » qui remet le compteur à zéro. L'auto-nettoyage n'est pas
  lançable à distance par l'interface Simply-Fi (sélecteur et code inconnus) : le guide explique comment
  le lancer sur le sélecteur de la machine.
  **Détection d'anomalies** (notification à haute priorité, une fois par anomalie) :
  - **Temps restant figé** : le temps restant ne bouge plus depuis 10 min alors que le cycle tourne ;
  - **Cycle plus long que prévu** : le cycle dure plus que la durée annoncée à son début, avec 15 min de marge ;
  - **Le cycle n'a pas démarré** : 2 min après un lancement depuis l'application ou « Relancer le même
    cycle », la machine n'est ni en cours, ni en pause, ni en départ différé (la notification donne son
    état, ou le code d'erreur s'il y en a un).

- **Historique enrichi** (onglet Historique) : en plus des statistiques du mois en cours, l'écran
  calcule sur tout l'historique la moyenne de cycles par semaine (depuis le premier cycle), la durée
  moyenne des cycles terminés, le nombre d'erreurs, un graphique à barres des cycles des 8 dernières
  semaines (lundi → dimanche) et les 5 programmes les plus utilisés avec leur part en %. Tout est calculé
  à partir des cycles déjà enregistrés, sans nouvelle donnée.
- **Surveillance veillée** : le service de surveillance écrit un battement de cœur à chaque cycle.
  Une alarme Android toutes les 15 min (et un contrôle au démarrage de l'app) vérifie que la
  surveillance tourne encore ; si elle a été tuée par le système, une notification « Surveillance
  arrêtée » propose « Relancer la surveillance » (ou d'ouvrir l'app). Le contrôle est reprogrammé après
  un redémarrage du téléphone, et la surveillance redémarre au boot si elle est activée. Au démarrage
  de l'app, si la batterie restreint l'app, une boîte propose « Ouvrir la batterie » (accès direct
  Android pour ignorer l'optimisation, au plus une fois tous les 3 jours). Le bouton batterie du guide
  d'installation utilise aussi cet accès direct.
- **Alertes utiles** : la notification permanente et le widget affichent l'heure de fin estimée du
  lavage (« fin vers 20:15 (reste 0:45) ») ou l'heure de départ estimée en différé. Si la machine ne
  répond plus pendant un cycle actif, une alerte « Machine injoignable pendant le cycle » arrive après
  3 minutes sans réponse (relevé toutes les 30 s pendant ce temps), avec la durée réelle et le programme.
  Le rappel « linge oublié » (20 min après la fin) cite aussi le filtre de la pompe, et le rappel
  d'entretien (30 cycles) se déclenche aussi si la machine a été laissée sur « Terminé » puis libérée.
- **Guide d'installation et d'appairage** (⚙ → « Guide d'installation et d'appairage ») : liste
  de vérifications en direct avec état ✓ / ⚠ / ✕ et bouton d'action vers le bon réglage Android ou
  l'écran utile : Wi-Fi activé et Wi-Fi maison connecté (nom), localisation Android activée,
  autorisations de l'app (Appareils à proximité + Localisation), notifications autorisées, batterie
  sans restriction, notification de fin de cycle activée, adresse IP, clé machine (facultative) et
  réponse de la machine. La liste se rafraîchit au retour dans l'app et avec « Actualiser ». Des
  étapes résument l'installation sur un nouveau téléphone (APK, appairage, batterie, widget, restauration).
- **Favoris personnalisables** (onglet Programmes, bouton « Gérer ») : jusqu'à 6 favoris, chacun avec
  un programme, une température (ou Auto) et un essorage (ou Auto / Sans). « Modifier » et « ✕ »
  changent ou suppriment un favori ; « Ajouter » en crée un. Chaque carte de favori a un bouton
  « ⚡ Lancer » pour envoyer le programme directement (mêmes contrôles machine en ligne / télécommande
  active que l'onglet Programmes). Le widget de l'accueil propose « ▶ Lancer <premier favori> »
  quand la machine est en ligne et hors cycle. Les favoris (et le verrou de l'application) sont
  sauvegardés avec « Sauvegarder réglages et historique » et restaurés avec la sauvegarde.
- **Sauvegarde et restauration** (boutons dans ⚙) : « Sauvegarder réglages et historique » enregistre un
  fichier JSON (au choix, par défaut `candy-bianca-sauvegarde-AAAA-MM-JJ.json`) avec les réglages
  (IP, port, unité, surveillance, plage silencieuse, compteur d'entretien, dernier lancement, dernier
  cycle terminé) et l'historique des cycles. La clé machine n'est incluse que si la case « Inclure la
  clé machine » est cochée (le fichier la contient alors en clair). Le verrou de l'application et son
  code ne sont jamais sauvegardés. « Restaurer une sauvegarde » lit le fichier, affiche un résumé, puis
  remplace les réglages et l'historique actuels (sans toucher au verrou). Un cycle encore en cours dans
  la sauvegarde est importé comme interrompu. Sans clé dans le fichier, la clé actuelle est conservée.
- **Partage par QR code entre téléphones** : ⚙ → « Afficher le QR code de configuration » (case
  « Inclure la clé machine », décochée par défaut) puis, sur l'autre téléphone, ⚙ → « Scanner un QR
  code » (appareil photo). Un résumé s'affiche avant d'appliquer : l'adresse, le port, la clé (si
  incluse), la surveillance, la plage silencieuse, le compteur d'entretien et les favoris sont repris
  en un geste, sans refaire l'appairage de la machine. L'historique, le dernier lancement et le verrou
  de l'application ne sont pas partagés. Le QR code contient la clé en clair si la case est cochée.
  La photo prise pour le scan est supprimée du cache après lecture, et un QR code dont l'adresse IP
  est vide ou absente est refusé. « Scanner un QR code » propose « Scanner en direct (aperçu caméra) »
  : l'aperçu s'ouvre dans l'app, avec un cadre de visée et une torche, et la lecture du QR code est
  automatique (sans photo ni confirmation ✓). En secours : « Prendre une photo » ou « Choisir une
  image » (capture d'écran du QR code). Un QR code de lien web (téléchargement de l'application) est
  signalé comme tel.
- **Accessibilité des dialogues** : cibles tactiles d'au moins 48 dp, libellés liés aux champs,
  titres de section annoncés par TalkBack, boutons et champs décrits (QR code, clé, heures),
  étapes de l'appairage et résultats de recherche annoncés automatiquement, textes d'aide agrandis.
- **Raccourcis de l'icône** : appui long sur l'icône de l'application → « Ouvrir les programmes »,
  « Ouvrir l'historique » ou « Scanner un QR code » (ouvre directement le scan en direct).
- **Widget de l'écran d'accueil** : ajouter « Candy Bianca » depuis l'écran d'accueil. Il affiche le même
  état que la notification permanente (titre, détail, temps restant, point de couleur) et propose
  **Pause**, **Arrêter** et **Relancer** (si un cycle terminé est mémorisé et qu'aucun cycle ne tourne).
  Toucher le widget ouvre l'application. Si la surveillance est désactivée dans ⚙, il l'indique sans
  bouton. Le relevé vient du service de surveillance (ou de l'application quand elle est ouverte).

## Limites

- Le téléphone doit être sur le même Wi-Fi (2,4 GHz) que la machine, avec l'isolation des clients
  désactivée sur la box, et pouvoir joindre l'IP de la machine.
- Pendant l'appairage, la fenêtre Android « se connecter à WIFIWASHMACHINE-xxxx » doit être acceptée ;
  si le téléphone refuse ou si le réseau machine n'apparaît pas, suivre l'aide affichée à l'étape 2
  (mode appairage actif, machine rallumée, téléphone près de la machine, Wi-Fi et localisation activés).
- Après l'appairage, la machine peut mettre 20 à 30 s à rejoindre le Wi-Fi maison ; si elle n'est pas
  trouvée tout de suite, utiliser « Rechercher la machine sur le réseau » dans ⚙.
- Même protocole que la version web : le départ différé (`DelVl`), le niveau de salissure autre
  que 3 et les températures/essorages restent à confirmer selon le firmware.
- Pas de fichier `.env`, pas de serveur web, pas d'outil « apprendre les programmes » (catalogue figé
  aux 8 programmes connus).

## Construire l'APK

Prérequis : JDK 17+, Android SDK (platform 34, build-tools 34.0.0), Gradle 8.7+.

```bash
cd android-native
ANDROID_HOME=/chemin/vers/android-sdk ./gradlew testDebugUnitTest assembleDebug
```

L'APK est produit dans `app/build/outputs/apk/debug/app-debug.apk` (signé avec la clé de debug,
installable sur téléphone via « sources inconnues »). L'APK n'est pas versionnée dans ce dépôt :
compilez-la localement. Pour la production, voir la release signée ci-dessous.

### APK release signée

La signature release utilise un keystore local, ignoré par git (`keystore.properties` et
`keystore/candy-release.jks`). Sans ces fichiers, `assembleRelease` produit une APK non signée.

```bash
ANDROID_HOME=/chemin/vers/android-sdk ./gradlew assembleRelease
```

L'APK signée est dans `app/build/outputs/apk/release/app-release.apk`. Version 1.12 (versionCode 16).
Gardez le keystore : chaque mise à jour doit être signée avec la même clé. Une APK release ne
s'installe pas par-dessus une APK debug : désinstallez d'abord l'ancienne version.

## Licence

Code publié sous licence [MIT](LICENSE).
