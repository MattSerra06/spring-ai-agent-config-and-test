# Spring AI — Agent Config and Test

Comparez la réponse de l’agent officiel à celle d’un brouillon sur un même message.
Cette application locale utilise Java 27, Spring Boot 4.2.0, Spring AI 2.1.0 et
[Spring AI Agent 0.8.0](https://github.com/spring-projects-experimental/spring-ai-agent) (expérimental).

## Démarrage

Avec un JDK 27 et Maven 3.9, lancez les tests sans clé API.

```sh
mvn test
```

Pour interroger OpenAI, définissez `OPENAI_API_KEY` dans votre environnement, puis lancez
`mvn spring-boot:run`. Le modèle par défaut est `gpt-4.1-mini` (variable `OPENAI_MODEL`).

Ouvrez [l’atelier local](http://127.0.0.1:8090). Remplacez le contenu de la compétence
`resume` par « Commence par le titre Synthèse et réponds en une phrase. ».
Gardez le critère « En bref » et cliquez sur **Comparer les réponses**.
Chaque panneau affiche les compétences chargées et indique si la réponse contient le
texte attendu, en respectant la casse. Le résultat dépend du modèle.

Chaque comparaison lance deux exécutions, potentiellement plusieurs appels facturés
si le modèle utilise les outils. Les messages et les instructions sont envoyés à OpenAI.
Le brouillon disparaît au rechargement de la page.

## Fonctionnement

- `GET /api/config` retourne le [prompt](src/main/resources/system-prompt.md) et les [compétences](src/main/resources/skills) chargés au démarrage.
- `POST /api/chat` exécute un `ChatClientAgent` avec la configuration officielle.
- `POST /api/playground` prend le même message et un champ `draft` au format de `GET /api/config`. Seuls les textes peuvent changer. L’outil `load_skill` lit le catalogue en mémoire de cette requête.

```sh
curl -X POST http://127.0.0.1:8090/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"Résume ce texte. La livraison est prévue le 20 juin."}'
```

Pour conserver une modification, éditez les fichiers Markdown puis redémarrez
l’application. Pour ajouter une compétence, créez `src/main/resources/skills/<nom>/SKILL.md`
et précisez dans le prompt quand la charger.

Cette première version est locale, sans authentification ni historique. Les deux variantes
partagent le même fournisseur et le même quota. Les campagnes en base, le juge LLM,
l’isolation en production et la publication Git automatisée restent à l’état de proposition.

## Documentation

- [Synthèse technique](docs/architecture-summary.md) — architecture cible, flux, garanties attendues, risques et recommandations.
- [Compte rendu de la conversation](docs/conversation-review.md) — échange d'analyse des trois schémas, en anglais, reformulé et structuré.
- [Diagrammes de référence](docs/diagrams.md) — trois vues Mermaid et correspondance avec les captures fournies.

Les captures originales sont à placer dans `docs/images/` (voir [inventaire](docs/images/README.md)). Les vues Mermaid constituent une transcription, et non une copie des captures.

## Principe directeur

Versionner, tester, approuver, déployer et surveiller le comportement d'un agent IA comme du logiciel, avec un environnement d'évaluation isolé de la production.
