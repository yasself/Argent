# Décisions d'architecture

| # | Décision | Pourquoi | Conséquence |
|---|---|---|---|
| 1 | Deux modules : `core` (Kotlin pur) et `app` (Android) | Le moteur se teste en quelques secondes, sans Android | Auth, Graph, Copilot, widget et interface sont séparés par packages dans `app` |
| 2 | Le moteur local fonctionne toujours ; Copilot enrichit | L'API Copilot est en préversion | Une panne de Copilot ne vide jamais le widget |
| 3 | Une échéance n'est retenue qu'avec son extrait d'origine | Ne rien inventer | Les formulations inhabituelles sont manquées plutôt que devinées |
| 4 | Réponse Copilot filtrée : références connues, valeurs autorisées, phrases contenant un nombre absent de la source rejetées | Limiter les affirmations inventées | Une affirmation fausse sans chiffre peut passer ; le moteur utilisé est toujours affiché |
| 5 | Copilot ne peut pas faire descendre un P0 local sous P1 | Une urgence prouvée ne doit pas disparaître | |
| 6 | Le mot « urgent » seul ne crée jamais une urgence | C'est l'avis de l'expéditeur | |
| 7 | Urgence, importance, délégation et statut sont séparés | Un dossier délégué peut rester critique | Il conserve son niveau P0 |
| 8 | Un message classé reste suivi, un message supprimé disparaît | Classer n'est pas traiter | Une vérification par message déplacé |
| 9 | Base chiffrée SQLCipher, clé scellée par Android Keystore ; réglages en AES-GCM | Données professionnelles sensibles | Environ 2 Mo de plus |
| 10 | Bases réelle et fictive distinctes | La démonstration ne doit jamais se mélanger au réel | |
| 11 | Identifiants Entra saisis dans l'application | Dépôt sans donnée d'entreprise, aucune recompilation | Une étape de saisie |
| 12 | Filtre de retour MSAL sans empreinte de signature | Changer de clé sans modifier le manifeste | Entra ID vérifie toujours l'URI complète |
| 13 | R8 désactivé | MSAL documente un support limité de l'obfuscation | APK plus lourd (45 Mo) |
| 14 | Injection de dépendances manuelle (`AppContainer`) | Un seul graphe d'objets | Hilt serait à envisager si l'application grandit |
| 15 | `SizeMode.Exact` et sections à hauteur estimée | One UI ne donne pas des cellules fixes | Une section qui ne tient pas est omise, jamais coupée |
| 16 | Synchronisation espacée à deux heures hors horaires de travail | Batterie | Une urgence de nuit attend, sauf actualisation manuelle |
| 17 | Aucune IA tierce livrée ; seule l'interface `AiEngine` existe | Règle de confidentialité | L'ajouter exige du code et une décision explicite |
| 18 | `targetSdk` 36, `compileSdk` 37.2 | Android 16 visé ; Compose 2026.12 exige 37.1 ou plus pour compiler | |
