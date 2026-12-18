# Carnet Mobile Money

Application Android qui tient la caisse et les finances d'un commerçant ou d'un particulier au Cameroun à partir des SMS Orange Money, MTN MoMo et bancaires reçus sur le téléphone. Les opérations sont lues automatiquement, classées, contrôlées et exportées en Excel ; une sauvegarde en ligne (Supabase) les rend disponibles sur plusieurs téléphones.

Historique des versions : voir `CHANGELOG.md`.

## Fonctions

### Base gratuite

- **Lecture des SMS** Orange Money, MTN MoMo et des principales banques, en temps réel, même application fermée. Les SMS inconnus peuvent être lus par une règle proposée par le service d'IA (données masquées, voir plus bas).
- **Journal et classement** : chaque opération est rangée dans une catégorie (vente, achat, loyer, salaires, transport, épargne / tontine…), avec motif et règles par contact.
- **Catégories personnelles** : création, masquage, import depuis Excel ou CSV, listes prêtes par métier, export.
- **Soldes** de chaque compte (OM, MoMo, banques, espèces) au début et à la fin de la période choisie, et après chaque opération ; contrôle de la chaîne des soldes (SMS manquants).
- **Faux paiements** : alerte « ne livrez pas » pour un SMS d'un expéditeur non officiel, pour un paiement dont le solde ne suit pas le solde précédent, ou pour un ID de transaction déjà reçu.
- **Épargne et tontines** : objectifs d'épargne, tontines (séances, tour de chaque membre, cotisations, rappels).
- **Porte-monnaie prépayé** : recharge par Orange Money ou MoMo en un geste, validée automatiquement.

### Applications à la carte (abonnement mensuel ou annuel, 14 jours d'essai)

| Application | Contenu |
| --- | --- |
| Caisse commerçant | Espèces, fond de caisse, comptage et écart, mode agent (dépôts et retraits clients, float) |
| Finances & budgets | Trésorerie, résultat du mois, budgets par poste, export Excel inclus, modèles Excel personnalisés |
| Analyse | Évolution sur 12 mois, ventes par jour et par heure, clients, dépenses inhabituelles, prévisions, budgets proposés |
| Suivi de l'argent | D'où vient l'argent (retrait, salaire) et ce qu'on en a fait |
| Dettes & créances | Qui me doit, à qui je dois, échéances |
| Multi-téléphones | Plusieurs téléphones ou points de vente sur un même compte |
| Alertes WhatsApp | Bilan du soir, écart de caisse, solde bas, échéances, envoyés au patron |
| Assistant IA | Classement automatique et réponses aux questions sur ses chiffres |

Packs : Particulier, Commerçant, Entreprise. Prix, contenu des packs, quotas et promotions se règlent dans le tableau de bord du superadmin.

### Export Excel

- **Rapport standard** : synthèse, journal avec une colonne de solde par compte et le total après chaque opération, à classer, espèces, finances, dettes, analyse.
- **Modèle de l'utilisateur** : un fichier .xlsx préparé dans Excel avec des balises. Une ligne de balises d'opération (`{date}`, `{categorie}`, `{entree}`, `{sortie}`, `{solde}`…) est répétée pour chaque opération avec sa mise en forme ; les balises de résumé (`{periode}`, `{ventes}`, `{resultat}`, `{cloture}`…) se placent n'importe où ; `{filtre:entrees}`, `{filtre:sorties}`, `{filtre:om}`… filtrent une feuille. Un fichier existant sans balises est reconnu par ses titres de colonnes. Le bouton « Modèle d'exemple » fournit un fichier prêt à modifier, avec la liste des balises.

## Installation de l'application

### APK compilé par GitHub

Chaque envoi dans le dépôt lance la compilation (onglet **Actions**, environ 5 minutes). L'APK `carnet-mobile-money.apk` est publié dans **Releases** et se télécharge depuis le téléphone.

### Avec Android Studio

Ouvrir le dossier du projet, attendre la synchronisation, puis **Build → Build APK(s)**. L'APK se trouve dans `app/build/outputs/apk/debug/`.

### Sur le téléphone

1. Ouvrir l'APK et autoriser l'installation. Si Play Protect avertit : **Plus de détails → Installer quand même**.
2. Ouvrir l'application et autoriser la lecture des SMS.
3. Android 13 et plus, si l'autorisation SMS est grisée : **Paramètres → Applications → Carnet Mobile Money → ⋮ → Autoriser les paramètres restreints**, puis **Autorisations → SMS → Autoriser**.
4. Tecno, Infinix, Itel, Xiaomi : régler la batterie de l'application sur **Aucune restriction** pour la lecture en temps réel.

La clé de signature fournie sert aux tests ; la remplacer par une clé privée avant toute diffusion.

## Serveur Supabase

### Projet

1. Créer un projet Supabase (région Europe de l'Ouest).
2. **Authentication → Providers → Email** : laisser Email activé et désactiver « Confirm email ».
3. Reporter l'URL du projet et la clé publique (`sb_publishable_…`) dans `app/src/main/java/cm/carnet/mobilemoney/CloudConfig.java`. Ne jamais y mettre la clé secrète (`sb_secret_…` ou `service_role`).

### Base de données

Dans **SQL Editor**, exécuter les fichiers de `supabase/` dans cet ordre (chacun peut être relancé sans danger) :

`schema.sql`, `portefeuille.sql`, `caisses.sql`, `finances.sql`, `categories.sql`, `suivi.sql`, `modules.sql`, `alertes.sql`, `ia.sql`, `promotions.sql`, `analyse.sql`, `epargne.sql`, `modeles.sql`, `securite.sql`.

Superadmin (une fois) :

```sql
insert into public.admin (user_id)
select id from auth.users where email = '2376XXXXXXXX@carnet-mm.app';
```

### Fonctions Edge et secrets

| Fonction | Rôle | Secrets (Edge Functions → Secrets) |
| --- | --- | --- |
| `whatsapp` | Envoi des alertes WhatsApp (API WhatsApp Business Cloud) | `WHATSAPP_TOKEN`, `WHATSAPP_PHONE_ID` |
| `ia` | Lecture des SMS inconnus, classement, assistant | `ANTHROPIC_API_KEY` ; facultatif : `IA_MODELE`, `IA_MODELE_QUESTION` |
| `admin-compte` | Réinitialisation du code secret d'un client par le superadmin (déployée sans vérification JWT par la passerelle : la fonction vérifie elle-même le jeton et le rôle de superadmin) | aucun |

Mise en place de WhatsApp : `docs/whatsapp-meta.md`.

### Tableau de bord du superadmin

`docs/admin/index.html`, publié par GitHub Pages (**Settings → Pages → main, dossier /docs**), à l'adresse `https://<compte>.github.io/<dépôt>/admin/`.

Onglets : aperçu, recharges et transferts reçus, comptes, applications et packs (prix, contenu, quotas), promotions, IA (règles de lecture proposées), paramètres (numéros de recharge, codes USSD, tarifs).

**Code secret oublié** : onglet Comptes → « Code secret ». Après avoir vérifié que l'appel vient bien du numéro du compte, le superadmin obtient un code provisoire de 8 caractères, affiché une seule fois, qu'il transmet au client. À la connexion avec ce code, l'application oblige le client à choisir son propre code. Chaque réinitialisation est notée dans `admin_journal` (20 au plus par heure et par superadmin). Le code d'un superadmin se change dans Supabase (Authentication → Users).

## Données et sécurité

- Les données sont isolées par compte (règles d'accès par ligne) et chiffrées en transit.
- Le superadmin ne voit pas les opérations des clients.
- Le service d'IA ne reçoit que des données masquées : numéros, noms et ID remplacés, totaux plutôt que SMS pour l'assistant.
- L'application ne demande jamais le code secret Orange Money ou MoMo.
- Le superadmin ne voit jamais le code secret d'un client : il ne peut que le remplacer par un code provisoire, que le client change aussitôt.
- Hébergement hors du Cameroun : prévoir la déclaration auprès de l'APDP (loi n° 2024/017) avant la commercialisation.

## Organisation du code

| Fichier | Rôle |
| --- | --- |
| `SmsParser.java`, `Analyzer.java`, `Txn.java` | Lecture des SMS, dédoublonnage, chaîne des soldes |
| `Caisse.java`, `Finances.java`, `Soldes.java`, `Analyse.java` | Caisse, catégories, résultat, soldes par période, analyses |
| `Dettes.java`, `Suivi.java`, `Epargne.java`, `Flotte.java` | Dettes et créances, suivi de l'argent, épargne et tontines, float agent |
| `FauxSms.java`, `ReglesIa.java`, `Classeur.java`, `Contexte.java` | Faux paiements, règles de lecture IA, classement automatique, contexte masqué |
| `Exporter.java`, `XlsxWriter.java`, `Xlsx.java`, `Modele.java`, `ImportCategories.java` | Export Excel, lecture de fichiers, modèles, import des catégories |
| `Modules.java`, `Tarif.java`, `Recharges.java`, `Alertes.java` | Applications et abonnements, tarifs, recharges, alertes |
| `Store.java`, `Cloud.java`, `SyncJob.java`, `SmsReceiver.java` | Base locale, sauvegarde en ligne, synchronisation, réception des SMS |
| `MainActivity.java` | Écrans |
