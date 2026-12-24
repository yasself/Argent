# Installation sur Galaxy S24 Ultra

## 1. Installer l'APK

1. Vérifiez votre version : **Paramètres › À propos du téléphone › Informations sur le logiciel**. Android 12 au minimum ; l'application cible Android 16.
2. Copiez `ELF-Executive-Assistant-1.0.0-arm64.apk` sur le téléphone et ouvrez-le depuis **Mes fichiers**.
3. Acceptez l'installation depuis cette source.
4. Si One UI refuse, **Paramètres › Sécurité et confidentialité › Blocage auto** en est souvent la cause. Désactivez-le le temps de l'installation, puis réactivez-le.

Par câble : `adb install ELF-Executive-Assistant-1.0.0-arm64.apk`.

Si le téléphone possède un profil professionnel, installez l'application selon les règles de votre DSI.

## 2. Ajouter le widget

1. Appui long sur une zone vide de l'écran d'accueil, puis **Widgets**.
2. Cherchez **ELF Assistant**.
3. Choisissez Compact (4×2), standard (4×4) ou Exécutif (4×6), puis **Ajouter**.
4. Appui long sur le widget pour l'agrandir : le contenu s'adapte à la place disponible.

Le format 4×6 demande une grille d'au moins six rangées : **appui long sur l'accueil › Paramètres › Grille de l'écran d'accueil**.

## 3. Fiabiliser l'actualisation

One UI peut mettre les applications en veille. **Paramètres › Applications › ELF Assistant › Batterie › Non restreinte**. Sans ce réglage, les synchronisations peuvent être nettement espacées.

Autorisez les notifications dans **Réglages › Briefings et alertes** de l'application.

## 4. Lire le widget

| Icône | Action |
|---|---|
| ✓ | Terminé (localement) |
| Horloge | Reporter d'une heure |
| Calendrier | Reporter à demain, début de journée |
| Personne et flèche | Marquer comme délégué |
| Enveloppe | Ouvrir le mail (absente en démonstration) |
| Étincelle | Nouvelle analyse |
| Œil | Masquer ou afficher les informations confidentielles |
| Flèche circulaire | Actualiser |

Un geste par erreur s'annule dans **Dossiers › Traités** ou **En attente**, avec **Remettre à traiter**.

## 5. Voir la réorganisation en démonstration

Touchez **Actualiser** sur le widget. À la première pression arrive un appel d'offres urgent : il passe en tête et le planning change. Les deux suivantes apportent une réponse attendue, puis la clôture d'un dossier. Le scénario repart de zéro chaque jour.

## Compiler soi-même

Prérequis : JDK 21, Android SDK (plateforme 37.2, build-tools 36 ou plus).

```bash
./gradlew :core:test :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

L'APK se trouve dans `app/build/outputs/apk/release/`. Pour signer avec votre clé, créez `keystore.properties` à la racine du projet (fichier ignoré par Git) :

```properties
storeFile=/chemin/vers/elf-personal.jks
storePassword=…
keyAlias=elf
keyPassword=…
```

Sans ce fichier, Gradle utilise la clé de débogage de votre machine. Gardez toujours la même clé : une autre empêche la mise à jour sur place et change l'URI de redirection Entra.
