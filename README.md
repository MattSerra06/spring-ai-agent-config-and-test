# Agent Studio — Spring AI Agent Config and Test

Agent Studio réunit un catalogue d’agents Spring AI, de prompts et de skills dans une interface Angular. Il permet de discuter avec une version publiée localement, de tester des variantes en brouillon et de suivre les appels aux sous-agents en direct.

## Documentation

Les documents de conception décrivent l’architecture cible. Les fonctionnalités du prototype local et leurs limites sont détaillées ci-dessous.

- [Synthèse technique](docs/architecture-summary.md) — architecture cible, flux, garanties attendues, risques et recommandations.
- [Compte rendu de la conversation](docs/conversation-review.md) — échange d'analyse des trois schémas, en anglais, reformulé et structuré.
- [Diagrammes de référence](docs/diagrams.md) — trois vues Mermaid et correspondance avec les captures fournies.

Les captures originales sont à placer dans `docs/images/` (voir [inventaire](docs/images/README.md)). Les vues Mermaid constituent une transcription des captures.

## Principe directeur

Versionner, tester, approuver, déployer et surveiller le comportement d'un agent IA comme du logiciel, avec un environnement d'évaluation isolé de la production.

## Démarrer en local

Prérequis testés à la compilation — JDK 25, Maven 3.9, Git, Node 24 et npm. Depuis la racine du dépôt, ouvrir deux terminaux.

```powershell
.\studio.ps1
```

```powershell
cd frontend
npm ci
npm start
```

Sous Windows, `studio.ps1` compile et lance Spring. Lors du premier lancement, le champ masqué permet de mémoriser la clé OpenAI. Windows la chiffre avec DPAPI pour le compte courant dans `%LOCALAPPDATA%\AgentStudio\openai.dpapi`. Le lanceur la transmet au processus Java. Les applications exécutées sous ce même compte peuvent également la déchiffrer. Les appels au modèle sont facturables.

- `.\studio.ps1 Save` enregistre ou remplace la clé pour les prochains lancements.
- `.\studio.ps1 Forget` efface la copie locale. Redémarrer le serveur pour terminer la session en cours.
- `.\studio.ps1 Simulation` lance le serveur sans utiliser la clé.

Le lancement manuel avec `mvn spring-boot:run` depuis `backend` utilise uniquement la configuration d’environnement. Pour tester le backend, exécuter `mvn test` dans ce même dossier.

Ouvrir http://localhost:4200. Angular transmet /admin et /api au serveur local sur le port 8080. Ne pas exposer ce prototype sur le réseau. Aucune authentification n’est installée.

## Catalogue local

Au premier démarrage, le backend initialise un dépôt indépendant dans `backend/.studio/catalog` à partir de `catalog/`. Les lancements suivants lisent le dernier commit de ce dépôt local. Les fichiers Markdown contiennent le manifeste YAML puis les instructions. Le nom du fichier correspond à l’identifiant stable. Une modification manuelle doit être commitée dans le dépôt local avant un rechargement.

```powershell
$base = 'http://127.0.0.1:8080'
Invoke-RestMethod "$base/admin/v1/status"
Invoke-RestMethod "$base/admin/v1/reload" -Method Post
Invoke-RestMethod "$base/api/v1/agents/finance.document-classifier/invoke" -Method Post -ContentType 'application/json' -Body '{"input":{"text":"Facture 302"}}'
Invoke-RestMethod "$base/admin/v1/evaluations/finance.document-classifier" -Method Post
```

## Sortie structurée

[Classification de documents](http://localhost:4200/#agents/finance.document-classifier/format) accepte du texte dans le champ `text`. **Tester en JSON** permet de choisir un exemple ou de saisir un document. **Passer au JSON** affiche l’objet transmis. **Lancer le test** envoie une requête indépendante et affiche la sortie validée.

Dans **Format JSON** du brouillon, définir les champs obligatoires, leur type, leurs valeurs et leur description. **JSON Schema** permet de modifier directement le schéma de sortie, y compris les objets imbriqués. Le schéma d’entrée est accessible sous l’éditeur. Adapter aussi les instructions si les champs ou les catégories changent. **Vérifier les schémas** contrôle la configuration localement sans garantie de prise en charge de tous les mots-clés par le fournisseur. Le simulateur produit seulement le champ `documentType` du contrat initial.

Le contrat est transmis séparément du texte du prompt. Spring valide l’entrée avant l’appel et la sortie avant de la renvoyer. Le contrat publié reste celui du catalogue. Un consommateur Java peut désérialiser une sortie stabilisée vers un `record`.

## Version publiée et brouillon

Dans le [prompt complet](http://localhost:4200/#agents/platform.default), la source en bas à droite de chaque passage ouvre la ressource correspondante. **Copier** reprend le texte transmis sans les libellés. Les instructions de l’agent précèdent les prompts associés. Dans un brouillon, les flèches de **Composition du prompt** et de **Prompts associés** changent le même ordre.

**Discuter** utilise l’agent publié dans le catalogue local. Aucune cible de production distante n’est configurée. La fiche et l’exécution utilisent le même code pour construire le prompt système.

**Outils disponibles** regroupe les skills et les délégations. Spring AI transmet les identifiants, les noms et les descriptions des skills dans la définition de `load_skill`, séparément du prompt système. Le modèle peut charger le texte d’un skill autorisé en appelant cet outil. **Agents délégués** permet de modifier les délégations pour un essai et indique quels agents peuvent solliciter l’agent consulté.

Seul l’agent qui reçoit la demande initiale peut déléguer. Il peut solliciter plusieurs spécialistes au cours de la même exécution. Chaque spécialiste utilise sa version publiée et ses skills. Le serveur retire les outils de délégation pour toute la durée de son appel, y compris en simulation. Un spécialiste lancé directement retrouve ses propres délégations. Les limites de 12 tours de modèle et 8 appels d’outils s’appliquent à l’ensemble de la demande.

### Suivre une réponse

Dans **Discuter** ou **Tester le brouillon**, ouvrir **Activité** et sélectionner un appel pour consulter la tâche, les skills chargés, le modèle et la réponse du sous-agent en cours. Les résumés de raisonnement sont facultatifs et proviennent du modèle. La simulation ne les génère pas. Les interventions restent consultables depuis chaque réponse dans l’onglet. Une sortie JSON en cours est provisoire jusqu’à validation par le serveur.

Les requêtes POST sur `/api/v1/agents/{id}/invoke` et `/admin/v1/editor/{id}/test` acceptent l’en-tête `X-Studio-Stream: 1`. Le serveur répond en NDJSON, avec un objet par ligne. `start` attribue un numéro à chaque appel, puis `summary`, `skill` et `text` alimentent l’affichage. `finish` ou `failed` termine l’appel. Seul `done` confirme la réponse finale de l’exécution. `error` ou une déconnexion interrompt la lecture. Sans cet en-tête, les routes conservent leur réponse JSON habituelle.

**Créer un brouillon** ouvre la copie de travail de l’agent. La première modification l’enregistre automatiquement. Le modèle se règle dans **Instructions**. Dans **Prompts associés** et **Skills**, modifier une ressource partagée change uniquement la copie de cet agent. **Prompt complet** permet de vérifier le texte assemblé sans appel au modèle. **Tester le brouillon** ouvre un fil d’essai séparé avec les étapes de l’exécution. L’envoi peut être facturé en mode OpenAI.

[Mes brouillons](http://localhost:4200/#brouillons) affiche les modifications récentes en premier. **Reprendre** rouvre le dernier élément modifié. **Supprimer** demande confirmation avant d’effacer le brouillon. Le navigateur conserve un brouillon par agent pour l’origine et la révision du catalogue en cours. Ne pas y placer de secrets. Une nouvelle révision ne reprend pas automatiquement les brouillons précédents. Les discussions restent en mémoire dans l’onglet. Une configuration de test différente démarre un nouveau fil d’essai.

Les routes `GET /admin/v1/editor/{id}?revision=…`, `POST /admin/v1/editor/{id}/preview` et `POST /admin/v1/editor/{id}/test` ne publient rien. La dernière reçoit `draft` et `input`. Un brouillon périmé est refusé avec HTTP 409. Les requêtes d’essai utilisent une copie du catalogue en mémoire et ne modifient ni Git ni les appels à `/api/v1/agents/{id}/invoke`.

## Exécution et évaluation

Sans clé, le moteur simule les sorties pour tester l’intégration. Le simulateur conversationnel restitue le texte. Le simulateur JSON reconnaît les exemples facture, devis et autre. Ces résultats ne mesurent pas la qualité d’un modèle.

Pour les appels réels, configurer localement `STUDIO_OPENAI_API_KEY`. Ces appels peuvent entraîner des frais. Ne jamais déposer de clé dans Git. Le juge utilise en plus `STUDIO_MODEL_JUDGE` et `STUDIO_JUDGE_API` (decisions ou responses).

| Profil | Modèle par défaut | Utilisation | Variable de configuration |
|---|---|---|---|
| standard | `gpt-6.1-terra` | Exercices et tâches courantes | `STUDIO_MODEL_STANDARD` |
| reasoning | `gpt-6.3-astra` | Tâches importantes, dont l’Analyste financier | `STUDIO_MODEL_REASONING` |

La fiche, le chat et le sélecteur du brouillon affichent les modèles renvoyés par le serveur. Le changement de profil dans un brouillon s’applique uniquement à son essai. Les modèles actifs sont consultables via `GET /admin/v1/status`.

Le projet utilise [Spring AI 2.1](https://spring.io/blog/2026/11/20/spring-ai-2-1-0-GA-available-now/) et [Spring AI Agent 0.8.0](https://spring.io/blog/2026/12/03/spring-ai-agent-announcement/) en incubation avant Spring AI 3. Les versions sont déclarées dans backend/pom.xml.
