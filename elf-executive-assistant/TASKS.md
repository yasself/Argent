# Avancement

État au 24 décembre 2026. « Vérifié » signifie exécuté, avec la preuve indiquée.

| Phase | État | Preuve ou manque |
|---|---|---|
| 1. Audit API, licences, contraintes | Fait | [Audit sourcé](docs/AUDIT_TECHNIQUE.md) |
| 2. Architecture et UX | Fait | [Décisions](DECISIONS.md) et [captures](docs/captures) |
| 3. Projet compilable | Vérifié | APK release arm64 et x86_64 compilés et signés |
| 4. Widget avec données fictives | Vérifié en test | Rendu réel des `RemoteViews`, 44 dimensions sans débordement |
| 5. Authentification et Graph | Développé, partiellement vérifié | Synchronisation testée face à un serveur simulé ; **aucune connexion réelle** |
| 6. Copilot | Développé, partiellement vérifié | Protocole testé face à un serveur simulé ; **API réelle jamais appelée** |
| 7. Priorisation et planification | Vérifié | Tests du moteur, dont le scénario d'appel d'offres |
| 8. Tests et batterie | Fait, sauf mesure | Aucune mesure de consommation sur téléphone |
| 9. APK et documentation | Fait | [Installation](docs/INSTALLATION.md) |

## Résultats des tests

@@TESTS@@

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
