# Avancement

État au 24 décembre 2026. « Vérifié » signifie exécuté, avec la preuve indiquée.

| Phase | État | Preuve ou manque |
|---|---|---|
| 1. Audit API, licences, contraintes | Fait | [Audit sourcé](docs/AUDIT_TECHNIQUE.md) |
| 2. Architecture et UX | Fait | [Décisions](DECISIONS.md) et [captures](docs/captures) |
| 3. Projet compilable | Vérifié | APK release arm64 et x86_64 compilés et signés |
| 4. Widget avec données fictives | Vérifié sur émulateur | Hébergé par Android 16 et mis à jour après une action ; rendu contrôlé à 44 dimensions. Lanceur One UI non essayé |
| 5. Authentification et Graph | Développé, partiellement vérifié | Synchronisation testée face à un serveur simulé ; **aucune connexion réelle** |
| 6. Copilot | Développé, partiellement vérifié | Protocole testé face à un serveur simulé ; **API réelle jamais appelée** |
| 7. Priorisation et planification | Vérifié | Tests du moteur, dont le scénario d'appel d'offres |
| 8. Tests et batterie | Fait, sauf mesure | Aucune mesure de consommation sur téléphone |
| 9. APK et documentation | Fait | [Installation](docs/INSTALLATION.md) |

## Résultats des tests

**Sur la JVM : 64 tests, 64 réussis**, analyse lint sans erreur.

| Suite | Tests | Couverture |
|---|---|---|
| `EngineTest` | 16 | Priorités, statuts, engagements, délégation, tentatives d'injection |
| `DeadlineTest` | 4 | Échéances en français et en anglais |
| `BoardTest` | 9 | Planning, briefings, assistant, protocole Copilot |
| `LoadTest` | 2 | 1 200 messages analysés en 1,9 s sur la machine de compilation ; contenus hostiles en moins de 30 ms |
| `SyncTest` | 19 | Synchronisation, erreurs, déconnexion et mode A, face à un serveur simulé |
| `RenderTest` | 10 | Widget à 44 dimensions et avec grande police, écrans, captures |
| `LaunchTest` | 4 | Ouverture à froid depuis le widget, navigation, sections des réglages |

**Sur un émulateur Android 16 (x86_64) : 3 tests, 3 réussis** (`DeviceTest`), exécutés avant les deux correctifs ci-dessous, qui ne touchent pas ces composants.

- Coffre Android Keystore, avec refus d'une donnée altérée
- Base et réglages chiffrés sur le disque
- Widget hébergé par le système, puis mis à jour après l'action « Terminé »

L'APK release x86_64 final a ensuite été parcouru en mode démonstration sur cet émulateur : dossiers ouverts à froid, assistant, réglages, sans plantage. Accueil, action « Terminé » et installation par-dessus une version existante ont été vérifiés sur la compilation précédente. L'APK arm64 destiné au téléphone vient du même code, mais n'a été exécuté nulle part.

Défauts trouvés par ces essais et corrigés :

- plantage si l'on ouvrait un dossier depuis le widget alors que l'application était fermée ;
- analyse très lente d'un email formé de milliers de sauts de ligne ou de chiffres.

**Non testé** : compte Microsoft 365 réel, API Copilot réelle, S24 Ultra et One UI, dictée, notifications affichées, consommation de batterie.

## À faire par vous

- [ ] Installer l'APK et ajouter le widget
- [ ] Confirmer que votre entreprise autorise cet usage
- [ ] Inscrire l'application dans Entra ID ([guide](docs/CONNEXION_MICROSOFT.md))
- [ ] Obtenir l'accord administrateur si vous voulez le mode A
- [ ] Coller votre prompt habituel, renseigner la matrice et les adresses de la Direction Générale
- [ ] Contrôler le classement pendant quelques jours et ajuster les pondérations

## Pistes ultérieures

- [ ] Quasi temps réel : notifications Graph, serveur et Firebase
- [ ] SDK Intune, si votre DSI l'exige
- [ ] Boîtes partagées et lecture des pièces jointes
- [ ] Brouillons de réponse soumis à validation
