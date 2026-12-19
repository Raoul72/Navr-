# Navigateur Galerie

Navigateur Android (Kotlin + Android WebView). Quand un site demande une photo, la **galerie** s'ouvre à la place de l'appareil photo.

## Obtenir l'APK (sans rien programmer)

1. Créez un compte gratuit sur github.com, puis un nouveau dépôt (« New repository »).
2. Envoyez-y tout le contenu de ce dossier (« Add file » > « Upload files », y compris le dossier `.github`).
3. Ouvrez l'onglet **Actions** > « Compiler l'APK » > **Run workflow**.
4. Au bout de 4 à 6 minutes, ouvrez l'exécution terminée et téléchargez l'artefact **GalerieBrowser-APK** (un zip contenant `app-debug.apk`).

Alternative : ouvrez le dossier dans Android Studio, puis menu Build > Build APK(s).

## Installer

1. Copiez `app-debug.apk` sur le téléphone et ouvrez-le.
2. Autorisez « Installer des applications inconnues » pour l'application utilisée (Fichiers, Chrome…).
3. Installez, puis ouvrez « Navigateur Galerie ».

## Utiliser

- Barre du haut : adresse ou recherche, actualiser, menu ⋮.
- Barre du bas : retour, avancer, accueil, favoris, onglets.
- Menu ⋮ : onglets (normal/privé), favoris, historique, téléchargements, version ordinateur, partage, **Tester caméra → galerie**, paramètres.
- Paramètres > Caméra et galerie > **Remplacer la caméra par la galerie** (activé par défaut).

## Vérifier la fonction principale

Menu ⋮ > « Tester caméra → galerie » : 6 tests (bouton photo, `capture="environment"`, `capture="user"`, formulaire classique, photos multiples, caméra en direct, vidéo). Les tests photo doivent ouvrir la galerie ; la caméra en direct et la vidéo restent normales.

## Limites techniques (Android WebView)

- Le remplacement agit sur les champs fichier (`<input type="file">`) via `onShowFileChooser`. Il ne peut pas (et ne doit pas) intercepter la caméra en direct (`getUserMedia`).
- Un site qui capture la photo avec `getUserMedia` + canvas (pas de champ fichier) utilise la vraie caméra.
- Navigation privée : pas d'historique, pas de cache, capture d'écran bloquée ; mais WebView partage les cookies entre onglets.
- Les notifications push des sites ne sont pas gérées par WebView (seules les notifications de téléchargement le sont).
- Connexion via Google : certains services refusent les navigateurs basés sur WebView.
