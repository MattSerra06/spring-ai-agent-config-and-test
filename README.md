# Spring AI — Agent Config and Test

Projet de conception d'une architecture de gestion des prompts, skills, agents personnalisés et évaluations pour une application Spring AI.

> Statut : proposition d'architecture. Aucun composant applicatif n'est implémenté ou validé par ces documents.

## Documentation

- [Synthèse technique](docs/architecture-summary.md) — architecture cible, flux, garanties attendues, risques et recommandations.
- [Compte rendu de la conversation](docs/conversation-review.md) — échange d'analyse des trois schémas, en anglais, reformulé et structuré.
- [Diagrammes de référence](docs/diagrams.md) — trois vues Mermaid et correspondance avec les captures fournies.

Les captures originales sont à placer dans `docs/images/` (voir [inventaire](docs/images/README.md)). Les vues Mermaid constituent une transcription, et non une copie des captures.

## Principe directeur

Versionner, tester, approuver, déployer et surveiller le comportement d'un agent IA comme du logiciel, avec un environnement d'évaluation isolé de la production.
