# ELF Executive Assistant

Application Android privée et widget d'écran d'accueil qui transforment les emails, le calendrier et les tâches Microsoft 365 en priorités concrètes : quoi faire maintenant, pourquoi, en combien de temps, et ce qui peut être délégué.

**Lecture seule** : l'application n'envoie, ne déplace et ne modifie rien dans Microsoft 365.

| Widget 4×2 | Widget 4×4 | Widget 4×6 | Journée |
|---|---|---|---|
| ![Widget compact](docs/captures/widget-4x2.png) | ![Widget standard](docs/captures/widget-4x4.png) | ![Widget exécutif](docs/captures/widget-4x6.png) | ![Écran Journée](docs/captures/app-journee.png) |

Captures produites par les tests, avec des données fictives. L'aspect exact sur One UI peut différer.

## Documentation

- [Installation sur le S24 Ultra, ajout du widget et compilation](docs/INSTALLATION.md)
- [Connexion à Microsoft 365 et configuration Entra ID](docs/CONNEXION_MICROSOFT.md)
- [Audit technique des API, licences et permissions](docs/AUDIT_TECHNIQUE.md)
- [Décisions d'architecture](DECISIONS.md)
- [Avancement et résultats des tests](TASKS.md)

## Trois modes

| Mode | Fonctionnement | Condition |
|---|---|---|
| **A. Microsoft 365 Copilot** | Copilot affine le classement et répond dans l'assistant ; le moteur local reste le socle | Licence Copilot et accord administrateur ; API en préversion |
| **B. Microsoft Graph** | Emails, calendrier, tâches et moteur local explicable | Compte Microsoft 365 et inscription Entra ID |
| **C. Démonstration** | Données fictives, aucun accès réseau | Aucune ; mode actif à l'installation |

Le moteur utilisé est affiché sur chaque dossier et chaque réponse.

## Comment un dossier est classé

1. Les messages sont regroupés par conversation et l'historique cité est retiré.
2. Le moteur repère en français et en anglais les demandes, décisions, validations, engagements, relances, clôtures et échéances.
3. **Importance** : somme des critères détectés, selon vos pondérations. **Urgence** : proximité de l'échéance, indicateur de suivi, ancienneté.
4. Le niveau P0 à P5 découle des deux, du statut et du caractère délégable.
5. Vos actions locales s'appliquent en dernier. Un dossier terminé ne revient que si un message ultérieur relance une demande.

Un destinataire de délégation n'est proposé que si sa responsabilité est **confirmée** dans la matrice.

## Sécurité

- Authentification MSAL avec PKCE ; ni mot de passe ni secret dans l'application.
- Base chiffrée (SQLCipher), réglages chiffrés (AES-GCM), clés dans Android Keystore, sauvegarde Android désactivée.
- Les emails sont traités comme des données non fiables. Un message qui tente de piloter l'assistant est signalé et n'est pas transmis à Copilot.
- La déconnexion efface les données professionnelles du téléphone.
- Le mode confidentialité retire objets, noms et réunions du widget. Sans lui, ces informations sont lisibles sur l'écran d'accueil.
- La dictée utilise le service vocal du téléphone : selon sa configuration, l'audio peut quitter l'appareil.

## Coûts récurrents

| Poste | Coût estimé |
|---|---|
| Application, modes B et C | 0 |
| Appels Microsoft Graph utilisés | 0 en plus de l'abonnement Microsoft 365 |
| Licence Microsoft 365 Copilot (mode A) | 0 si vous l'avez déjà ; sinon environ 30 USD par utilisateur et par mois pour l'offre entreprise, chiffre issu de sources tierces à confirmer. L'offre Business est affichée à partir de 18 USD sur [la page Microsoft](https://www.microsoft.com/en-us/copilot/pricing/business), en promotion |
| Serveur temps réel (option non développée) | Selon l'hébergeur choisi |

## Limitations

- **Aucune connexion à un vrai compte Microsoft 365 n'a été testée**, ni l'API Copilot réelle. Les échanges ont été vérifiés face à un serveur simulé d'après la documentation.
- Essais menés sur un émulateur Android 16, pas sur un S24 Ultra ni dans le lanceur One UI. La consommation de batterie n'a pas été mesurée.
- Les priorités et l'historique de Copilot dans Outlook ne sont pas accessibles ; voir l'audit.
- Le moteur local repose sur des règles et un lexique. Il peut manquer une demande implicite ou mal lire une formulation ambiguë. Les durées sont des estimations forfaitaires.
- Les dates chiffrées sont lues au format jour/mois, y compris dans les emails anglais.
- Actualisation toutes les 15 minutes au mieux ; Android et One UI peuvent l'espacer. Hors horaires de travail, toutes les deux heures.
- Seuls la boîte de réception, ses sous-dossiers directs et les éléments envoyés sont suivis en continu. Boîtes partagées et archives en ligne exclues.
- L'extraction porte sur les 4 000 premiers caractères d'un message. Les pièces jointes ne sont pas lues.
- « Ouvrir dans Outlook » utilise le lien Web officiel : selon le téléphone, il s'ouvre dans l'application ou le navigateur.
- Votre organisation peut bloquer l'application (accès conditionnel, Intune). ELF n'intègre pas le SDK Intune.
- Aucune IA tierce n'est livrée ; seul un point d'extension existe.
