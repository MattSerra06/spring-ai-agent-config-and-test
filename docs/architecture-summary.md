# Synthèse technique — Gestion des prompts, skills et évaluations IA

**Statut :** proposition d'architecture issue de trois schémas et de leur analyse conversationnelle (11 décembre 2026). Ce document distingue les décisions représentées des recommandations issues de la revue. Il ne valide ni une implémentation Spring AI ni les garanties d'infrastructure.

## 1. Objectif

Construire un cycle d'amélioration continue du comportement de l'agent : permettre aux administrateurs de modifier prompts et skills, d'expérimenter immédiatement, de mesurer les régressions avant publication, puis de gouverner les changements via Git. Les utilisateurs disposent en parallèle d'un agent officiel et d'agents personnalisables, sans pouvoir modifier la configuration officielle.

## 2. Architecture cible représentée

| Composant | Responsabilité |
|---|---|
| Pods backend IA Production | Chat, catalogue en mémoire synchronisé depuis `main`, chargement dynamique via `load_skill(nom)`, assemblage des instructions et streaming. |
| DB Production | `custom_agents` et historique des conversations ; non utilisée par les campagnes d'évaluation. |
| Pod dédié Playground & Eval | Overrides éphémères, campagne asynchrone, contrôles déterministes et LLM juge sans outils, pont Git et tâche planifiée. |
| DB Évaluations | `eval_scenarios` (prompts, critères, outils attendus), `eval_runs` (hash, statut, taux de succès), `eval_results` (scores, réponses, feedback). |
| Socle des tests | Snapshot métier figé de trois mois en lecture seule, horloge configurable `fixed-date`, quota LLM dédié, outils read-only. |
| Dépôt Git | Source de vérité : `system-prompt.md` et `skills/*/SKILL.md` sur `main`. |
| CI/CD statique | Vérification Markdown, métadonnées YAML et conventions de nommage ; pas d'accès à la DB ni au LLM. |
| Observabilité | Métriques des campagnes pré-PR et planifiées, hors bruit du Playground ; scores, succès, latence, alertes. |

La production utilise des données métier temps réel, un quota LLM distinct et les configurations approuvées. L'évaluation utilise les données figées et les overrides du brouillon. L'isolation est un objectif à vérifier techniquement, pas une garantie déjà démontrée.

## 3. Parcours administrateur

1. Modifier visuellement le prompt système et/ou plusieurs skills en brouillon local.
2. Envoyer un message de test avec les overrides au pod Eval ; résolution en mémoire, réponse en streaming. Aucune branche Git n'est créée pendant l'exploration.
3. **Lancer les tests** : campagne asynchrone sur les scénarios DB, un run actif à la fois et parallélisme borné ; calcul du hash du contenu.
4. Exécuter les contrôles déterministes et le LLM juge sans outils ; persister PASS/FAIL, scores, réponses et feedback ; publier les métriques.
5. **Ouvrir la PR** : vérifier que le hash correspond au dernier run validé, créer la branche, le commit et la PR. Joindre le rapport de test et poster le Commit Status `ai-evals` sur le SHA.
6. La CI statique vérifie le contenu. Les deux checks requis sont le lint et `ai-evals`. Après revue et merge sur `main`, les pods Production et Eval synchronisent leur catalogue.

En continu, une tâche planifiée rejoue les scénarios sur `main` avec le snapshot figé pour repérer les régressions ou une dérive du modèle.

## 4. Parcours utilisateur

**Agent par défaut.** Le backend récupère le prompt officiel et le catalogue des skills en mémoire, appelle le modèle et les outils métier autorisés, charge les skills nécessaires et stream la réponse. L'historique est sauvegardé en DB Production. Pas d'appel Git ni de lecture de configuration custom sur ce chemin.

**Agent personnalisé.** L'utilisateur crée un agent avec un nom, des instructions additionnelles (ton, format, contexte), des préférences de modèle et de skills. La configuration est stockée dans `custom_agents`, rattachée à l'utilisateur. Lors du chat, l'`agentId` permet au backend de résoudre cette configuration et de combiner le prompt officiel, les skills et `additional_instructions`. Les endpoints utilisateurs n'acceptent pas d'override des fichiers officiels.

La personnalisation est censée rester subordonnée au socle officiel ; une délimitation textuelle ne garantit toutefois pas le respect des règles par un LLM.

## 5. Forces du design

Git rend les changements auditables et réversibles ; l'isolation du Playground et des évaluations vise à protéger le trafic utilisateur. Le hash lie une campagne au contenu évalué. Le snapshot et l'horloge figée réduisent les variations liées aux données et au temps. La CI statique évite de donner aux runners des accès métier et LLM. Le chargement dynamique des skills favorise la modularité. Le monitoring planifié établit une boucle de mesure après publication.

## 6. Points à sécuriser avant une mise en production

Les éléments suivants sont des recommandations de la revue, pas des fonctionnalités confirmées par les schémas.

| Risque | Recommandation |
|---|---|
| Prompt injection et conflits d'instructions | Enforcer les autorisations côté serveur : identité utilisateur, RBAC, allowlists d'outils/skills, validation des paramètres, isolation des données et règles métier. Ne jamais déléguer une décision d'accès au modèle. |
| Reproductibilité partielle | Enregistrer modèle/déploiement/version disponible, paramètres d'inférence, versions des prompts/skills/outils/scénarios/judge, snapshot et horloge. Répéter des scénarios stochastiques si nécessaire. |
| Juge LLM imparfait | Rubriques explicites, jeux de référence annotés par des humains, version du judge et suivi de son accord avec les évaluations humaines. Favoriser les assertions déterministes quand elles sont possibles. |
| Déploiement multi-réplicas | Construire un bundle immuable versionné ; activation atomique par pod, visibilité de la version active, rollback et politique de version par requête/conversation. |
| Course entre évaluation et merge | Hasher l'ensemble effectif prompt + skills, inclure la révision de base, associer le statut au SHA exact testé, réévaluer si la configuration résultante change avant merge. |
| Isolation et confidentialité | Séparer identités techniques, réseau, credentials, quotas et ressources ; vérifier réellement les outils read-only ; gouverner la rétention et l'anonymisation éventuelle du snapshot et des logs. |
| Couverture du monitoring | Ajouter observabilité de production : erreurs de tools, latence, coûts, feedback et signaux de qualité, avec règles de confidentialité. |

Le snapshot de trois mois stabilise les entrées, mais ne rend pas les sorties du modèle déterministes. Une baisse de score est un signal à investiguer, pas nécessairement la preuve d'une régression du seul modèle.

## 7. Stratégie d'évaluation et d'évolution

Avant de multiplier les nouvelles capacités, établir une baseline de scénarios représentatifs : cas connus réussis, cas connus échoués, outils attendus, critères métier, et tests adversariaux. Comparer les résultats par catégorie et skill plutôt que seulement par score global. La baseline permet d'observer les gains et les régressions locales.

Distinguer trois boucles complémentaires : pré-release (effet d'un changement), campagnes planifiées sur `main` (stabilité sur entrées fixes), observabilité production (qualité réelle et incidents opérationnels).

Les extensions évoquées lors de la revue sont le routage/fallback des modèles et coûts, contrôle d'accès des tools/skills, canary et rollback automatisé, gestion du cycle de vie des datasets, tracing distribué, tests adversariaux, dépendances/versioning des skills et gouvernance des données. Elles ne constituent pas une exigence de première version.

## 8. Questions de conception encore ouvertes

- Comment construire et publier un bundle cohérent, détecter un changement de base Git et synchroniser tous les pods ?
- Comment garantir une campagne active à la fois à travers redémarrages et plusieurs réplicas ?
- Quels scénarios, seuils et règles d'agrégation déterminent le statut `ai-evals` ?
- Quelles limites de concurrence et quels quotas garantissent l'isolation du Playground et des campagnes ?
- Comment gérer l'identité, les droits des custom agents, les préférences de modèle et les outils read-only ?
- Comment renouveler les snapshots sans perdre la comparabilité historique ?

## Sources et limites

Trois schémas fournis dans la conversation : architecture générale, parcours admin et parcours utilisateur. Voir [diagrammes](diagrams.md) et [compte rendu de revue](conversation-review.md). La baseline et les mesures de mitigation sont des recommandations ; aucune vérification du code, des permissions ou de l'infrastructure n'a été effectuée.
