# Audit technique Microsoft 365

Audit réalisé le 24 décembre 2026 sur les documentations officielles. La date entre parenthèses est celle de la dernière mise à jour de la page consultée. Rien n'a été vérifié sur un tenant réel.

## Conclusions

| Question | Réponse |
|---|---|
| Les priorités de Copilot dans Outlook sont-elles lisibles par API ? | **Non.** Aucune propriété de ce type sur `message`, ni en v1.0 ni en beta. |
| Mes instructions personnalisées Copilot sont-elles réutilisables ? | **Aucune API trouvée** dans les pages Copilot consultées. Le prompt se recopie dans les réglages de l'application. |
| Mes conversations Copilot existantes sont-elles réutilisables ? | **Pas par cette application.** L'API d'export n'accepte que des permissions applicatives, donc un serveur et un administrateur. |
| Peut-on interroger le vrai Microsoft 365 Copilot ? | **Oui, en préversion**, avec licence Copilot et accord d'un administrateur. |
| Peut-on se passer de Copilot ? | **Oui.** Le mode B n'utilise que des API Graph en disponibilité générale. |

## API Copilot Chat

Sources : [vue d'ensemble](https://learn.microsoft.com/en-us/microsoft-365/copilot/extensibility/api/ai-services/chat/overview) (2 juillet 2026), [création de conversation](https://learn.microsoft.com/en-us/microsoft-365/copilot/extensibility/api/ai-services/chat/copilotroot-post-conversations) (30 octobre 2026), [envoi d'un message](https://learn.microsoft.com/en-us/microsoft-365/copilot/extensibility/api/ai-services/chat/copilotconversation-chat) (26 mars 2026).

- **Statut** : préversion, sous `/beta` uniquement. Microsoft indique que l'usage en production n'est pas pris en charge et que l'API peut changer.
- **Licence** : incluse sans surcoût pour un utilisateur disposant du module Microsoft 365 Copilot. Aucun accès sans ce module.
- **Permissions** : déléguées uniquement, et **toutes** obligatoires (liste plus bas). Comptes personnels non pris en charge.
- **Limites documentées** : réponses textuelles seulement, aucune action, risque de dépassement de délai sur les tâches longues. La recherche Web doit être désactivée à chaque message, ce que fait l'application.
- **Quotas** : aucun chiffre publié sur ces pages. L'application se limite elle-même (60 min entre analyses et 12 requêtes par jour par défaut ; 15 min si un dossier P0 apparaît).
- **Arrière-plan** : les pages n'en traitent pas. L'appel reste délégué, donc dépendant d'une session valide.

## Priorités Copilot dans Outlook

La [page d'aide « Prioritize my inbox »](https://support.microsoft.com/en-US/Outlook/copilot-outlook/prioritize-my-inbox) décrit une priorité haute, normale ou basse, réglée dans Paramètres › Copilot › Prioritize. La [ressource `message`](https://learn.microsoft.com/en-us/graph/api/resources/message) (10 novembre 2026) n'expose que :

- `importance` : valeur fixée par l'expéditeur ;
- `inferenceClassification` : onglet Prioritaire ou Autres ;
- `flag` : indicateur de suivi.

Aucune n'est la priorité Copilot. L'application n'utilise que `flag` dans son classement et ne présente jamais les deux autres comme un avis de Copilot.

## Historique Copilot

- [API d'export des interactions](https://learn.microsoft.com/en-us/microsoft-365/copilot/extensibility/api/ai-services/interaction-export/resources/aiinteractionhistory) (24 mars 2026) : permission **applicative** `AiEnterpriseInteraction.Read.All`, accès délégué non pris en charge. Inutilisable depuis un téléphone sans secret.
- [Notifications d'interactions](https://learn.microsoft.com/en-us/microsoft-365/copilot/extensibility/api/ai-services/change-notifications/aiinteraction-changenotifications) (26 mars 2026) : accès délégué possible, mais serveur public requis et pas de reprise de l'historique.

## Microsoft Graph

| Sujet | Constat | Choix |
|---|---|---|
| [Delta mail](https://learn.microsoft.com/en-us/graph/api/message-delta) (13 novembre 2026) | Suivi dossier par dossier ; 5 000 messages au plus avec un filtre de date | Réception, sous-dossiers directs (25 au plus) et éléments envoyés |
| [Jeton delta expiré](https://learn.microsoft.com/en-us/graph/delta-query-overview) (14 mai 2026) | `410 Gone` ou `syncStateNotFound` | Relecture complète automatique |
| [calendarView](https://learn.microsoft.com/en-us/graph/api/user-list-calendarview) (19 juin 2026) | UTC par défaut | Conversion locale vers Africa/Casablanca |
| [Tâche To Do](https://learn.microsoft.com/en-us/graph/api/resources/todotask) (22 octobre 2026) | La page delta indique une permission d'écriture comme minimum | Lecture simple avec `Tasks.Read`, sans delta |
| [Limites](https://learn.microsoft.com/en-us/graph/throttling-limits) (19 novembre 2026) | 10 000 requêtes par 10 min et 4 simultanées par boîte et par application | Requêtes séquentielles, `Retry-After` respecté |
| [Notifications de changement](https://learn.microsoft.com/en-us/graph/api/resources/subscription) (17 septembre 2026) | Point d'accès HTTPS public ; expiration sous 7 jours pour Outlook (1 jour avec contenu) | Option documentée, non incluse en V1 |

## Permissions exactes

Toutes sont **déléguées** et **en lecture seule**. La colonne administrateur vient de la [référence des permissions](https://learn.microsoft.com/en-us/graph/permissions-reference) (24 décembre 2026).

| Permission | Mode | Administrateur requis par défaut |
|---|---|---|
| `User.Read` | B et A | Non |
| `Mail.Read` | B et A | Non |
| `Calendars.Read` | B et A | Non |
| `Tasks.Read` | B et A (facultative) | Non |
| `Sites.Read.All` | A | Non |
| `Chat.Read` | A | Non |
| `People.Read.All` | A | **Oui** |
| `OnlineMeetingTranscript.Read.All` | A | **Oui** |
| `ChannelMessage.Read.All` | A | **Oui** |
| `ExternalItem.Read.All` | A | **Oui** |

Votre organisation peut exiger un accord administrateur même pour les permissions du mode B : c'est un réglage du tenant.

Autorisations Android présentes dans l'APK (manifeste fusionné) :

| Autorisation | Usage |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Connexion Microsoft et appels Graph |
| `POST_NOTIFICATIONS` | Briefings et alertes critiques ; demandée à l'utilisateur |
| `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE` | Ajoutées par WorkManager pour la synchronisation planifiée |
| `NFC` | Ajoutée par une dépendance de MSAL (YubiKit) pour les clés de sécurité ; ELF ne l'utilise pas |

Ni contacts, ni stockage, ni accessibilité, ni lecture des notifications.

## Android

- [Glance 1.2.0](https://developer.android.com/jetpack/androidx/releases/glance), stable depuis le 26 août 2026.
- [WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work) : 15 minutes au minimum entre deux tâches périodiques, sans garantie d'exactitude.
- [MSAL Android 8.7.1](https://github.com/AzureAD/microsoft-authentication-library-for-android/releases) : dernière version stable, dépôt Maven Duo toujours exigé.

## Option quasi temps réel (non développée)

`Graph → webhook HTTPS → file d'attente → Firebase Cloud Messaging → synchronisation delta sur le téléphone`

Le serveur n'aurait à transmettre qu'un signal, sans contenu d'email. Il devrait valider le `clientState`, renouveler les abonnements avant leur expiration et conserver les jetons dans un coffre. Cette option ajoute un hébergement, une surface d'attaque et une validation de votre DSI. Le téléphone réutiliserait `Scheduler.syncNow` sans autre changement.
