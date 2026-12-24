# Connexion à votre compte Microsoft 365

L'application n'embarque aucun identifiant. Il faut inscrire une application dans Microsoft Entra ID, une seule fois, puis saisir deux identifiants dans ELF. Si votre organisation bloque ces inscriptions, transmettez cette page à votre administrateur.

> Vérifiez d'abord que votre entreprise autorise la consultation de vos emails professionnels par une application personnelle.

## 1. Relever l'URI de redirection

Dans ELF : **Réglages › Compte et moteur › Connexion Microsoft 365**, puis **Copier l'URI**. Elle a cette forme :

`msauth://com.elf.assistant/<empreinte de signature encodée>`

Elle dépend de la clé qui a signé l'APK. Un APK signé avec une autre clé a une autre URI.

## 2. Inscrire l'application

1. Ouvrez [entra.microsoft.com](https://entra.microsoft.com) puis **Inscriptions d'applications › Nouvelle inscription**.
2. Nom : `ELF Executive Assistant`.
3. Types de comptes : **cet annuaire d'organisation uniquement**.
4. Enregistrez, puis notez l'**ID d'application (client)** et l'**ID de l'annuaire (locataire)**.

## 3. Déclarer la plateforme Android

1. **Authentification › Ajouter une plateforme › Android**.
2. Nom du package : `com.elf.assistant`.
3. Empreinte de signature : la partie de l'URI après la dernière barre oblique, décodée (`%2B` devient `+`, `%2F` devient `/`, `%3D` devient `=`).
4. Vérifiez que l'URI affichée par Entra est identique à celle de l'application.

Ne créez **aucun secret client** : une application mobile est un client public protégé par PKCE.

## 4. Ajouter les permissions

**Autorisations d'API › Microsoft Graph › Autorisations déléguées** :

- **Mode B** : `User.Read`, `Mail.Read`, `Calendars.Read`, `Tasks.Read`
- **Mode A, en plus** : `Sites.Read.All`, `People.Read.All`, `OnlineMeetingTranscript.Read.All`, `Chat.Read`, `ChannelMessage.Read.All`, `ExternalItem.Read.All`

Pour le mode A, un administrateur doit cliquer sur **Accorder le consentement**. N'ajoutez ces permissions que si vous voulez vraiment Copilot : elles couvrent Teams, SharePoint et les transcriptions.

## 5. Se connecter

1. Saisissez les deux identifiants dans ELF, puis **Se connecter avec Microsoft**.
2. Authentifiez-vous sur la page Microsoft ou dans Authenticator.
3. La première synchronisation analyse 14 jours et peut durer quelques minutes.
4. Pour Copilot : **Réglages › Compte et moteur › Microsoft 365 Copilot**.

## En cas de blocage

| Message | Cause probable |
|---|---|
| Approbation administrateur requise | Votre tenant interdit le consentement utilisateur, ou vous activez le mode A |
| `redirect_uri` non valide | L'URI déclarée ne correspond pas à la signature de l'APK installé |
| Appareil non conforme | Une règle d'accès conditionnel impose un appareil géré par Intune |
| Protection Intune exigée | Votre organisation impose une stratégie de protection que cette application n'intègre pas |
| Copilot 403 | Licence Copilot absente ou consentement administrateur manquant |

Ces règles relèvent de votre organisation. ELF ne cherche pas à les contourner.
