# Spring AI — Agents par projet

Un seul projet Maven sous Java 27, Spring Boot 4.2.0, Spring AI 2.1.0 et
[Spring AI Agent 0.8.0](https://github.com/spring-projects-experimental/spring-ai-agent).
Le chat et l’atelier utilisent OpenAI. [GPT-6.1 Terra](https://developers.openai.com/api/docs/models/gpt-6.1-terra) est le modèle par défaut pour les exercices.
Sélectionnez [GPT-6.3 Astra](https://developers.openai.com/api/docs/models/gpt-6.3-astra) pour les tâches importantes.
Dans le chat, ce choix reste actif jusqu’au changement de conversation ou d’agent et ne modifie pas le profil enregistré.
Dans l’atelier, le même modèle traite les deux variantes.

## Lancer en local

Avec le JDK 27 et Maven 3.9, lancez `mvn verify` pour tester sans clé API.
Pour démarrer l’application dans Bash, saisissez la clé et un mot de passe local.

```bash
read -rsp 'Clé OpenAI : ' OPENAI_API_KEY && echo
read -rsp 'Mot de passe local : ' APP_USERS_LOCAL && echo
export OPENAI_API_KEY APP_USERS_LOCAL
mvn spring-boot:run
```

Connectez-vous avec le nom **local** et le mot de passe choisi.
Pour ajouter des comptes, définissez par exemple `APP_USERS_ALICE` et
`APP_USERS_BOB` avant le démarrage. Chacun possède ses agents et ses conversations.
Ne réattribuez pas un nom de compte, car il identifie aussi son historique sur disque.

- [Conversations](http://127.0.0.1:8090/chat.html) — sélectionnez un projet et un agent. Envoyez un message ou cliquez sur **Créer** pour ajouter vos instructions, choisir un modèle et restreindre les compétences. **Modifier** met à jour la personnalisation pour les prochains messages, y compris dans les conversations reprises.
- [Atelier](http://127.0.0.1:8090/) — comparez l’agent officiel et un brouillon sur un même exemple. Le contrôle recherche le texte attendu en respectant la casse. Changer d’agent ou recharger la page abandonne le brouillon. Les comparaisons restent hors de l’historique.

`OPENAI_MODEL` remplace le modèle par défaut. `OPENAI_MODELS` définit les modèles proposés dans les menus, séparés par des virgules, par exemple `gpt-6.1-terra,gpt-6.3-astra`. Utilisez uniquement des modèles accessibles avec votre clé et compatibles avec les outils.

## Catalogue dans le monorepo

| Projet | Agent | Exemple |
| --- | --- | --- |
| bureau | [synthese](src/main/resources/projects/bureau/agents/synthese) | Résumer un compte rendu en trois puces |
| bureau | [redaction](src/main/resources/projects/bureau/agents/redaction) | Proposer un e-mail de report de réunion |
| dev | [revue](src/main/resources/projects/dev/agents/revue) | Vérifier les cas limites d’une méthode Java |
| dev | [explication](src/main/resources/projects/dev/agents/explication) | Expliquer un extrait de code sans outil |

Pour ajouter un agent officiel, créez ce dossier avec des noms en minuscules ASCII, chiffres ou tirets.

```text
src/main/resources/projects/<projet>/agents/<agent>/
├── system-prompt.md
└── skills/<competence>/SKILL.md
```

Seul le prompt est obligatoire. Précisez quand appeler `load_skill` et avec quel nom.
Relancez `mvn clean spring-boot:run` après une modification. Le catalogue est chargé au
démarrage, sans dépôt externe ni GitHub App. Conservez `bureau/synthese`, l’agent par défaut.
Tous les comptes peuvent utiliser les projets de démonstration.

## Données et appels

- Les personnalisations et les échanges terminés sont stockés dans H2, sous `./data/`, hors Git. Le fichier local n’est pas chiffré. Protégez son accès et utilisez le même répertoire de lancement après redémarrage.
- Les messages, le prompt, les préférences et jusqu’aux 20 derniers échanges sont envoyés à OpenAI. Une comparaison lance deux exécutions. Les outils peuvent entraîner des appels supplémentaires facturés. La clé reste côté serveur.
- `GET /api/session` fournit les agents officiels, les modèles et le jeton à transmettre dans `X-CSRF-TOKEN` pour les POST de la même session. `GET /api/config?base=dev/revue` lit un agent officiel. `POST /api/chat` et `POST /api/playground` servent aux comparaisons synchrones.
- `GET /api/agents` et `POST /api/agents` listent et enregistrent les personnalisations. `GET /api/conversations` liste les conversations et `GET /api/conversations/{id}` restitue leurs échanges.
- `POST /api/chat/stream` accepte par exemple `{"base":"dev/revue","message":"Relis cette méthode…"}`. Ajoutez `agentId` pour utiliser une personnalisation ou `conversationId` pour reprendre un fil. Chaque ligne JSON contient un fragment `delta`, puis une dernière ligne donne la réponse complète, les compétences chargées et l’identifiant de conversation. En cas d’échec, vérifiez la présence du résultat final avant de considérer la réponse comme enregistrée.

L’application écoute sur 127.0.0.1. L’isolation de production, les campagnes d’évaluation,
le juge LLM et la publication Git automatisée restent à l’état de proposition.

## Documentation

- [Synthèse technique](docs/architecture-summary.md) — architecture cible, flux, garanties attendues, risques et recommandations.
- [Compte rendu de la conversation](docs/conversation-review.md) — échange d'analyse des trois schémas, en anglais, reformulé et structuré.
- [Diagrammes de référence](docs/diagrams.md) — trois vues Mermaid et correspondance avec les captures fournies.

Les captures originales sont à placer dans `docs/images/` (voir [inventaire](docs/images/README.md)). Les vues Mermaid constituent une transcription, et non une copie des captures.

## Principe directeur

Versionner, tester, approuver, déployer et surveiller le comportement d'un agent IA comme du logiciel, avec un environnement d'évaluation isolé de la production.
