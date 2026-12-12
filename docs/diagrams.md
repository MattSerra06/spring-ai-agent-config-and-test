# Diagrammes de référence

Transcriptions Mermaid des trois captures de la conversation. Les schémas sont simplifiés pour la lisibilité et ne remplacent pas les images originales. Voir [inventaire des captures](images/README.md).

## 1. Architecture globale — prompts, skills et évaluations IA

```mermaid
flowchart LR
  U["Utilisateur classique"] -->|Chat| P
  A["Admin — GUI / Playground"] -->|Overrides / Tests / PR| E
  subgraph PROD["Production — trafic utilisateurs"]
    P["Pods Backend IA<br/>Prompt officiel + skills + additional_instructions"]
    P <--> PD[("DB Production<br/>custom_agents / historique")]
    P --> PL["LLM et outils métier live"]
  end
  subgraph EVAL["Évaluation isolée"]
    E["Pod Playground + moteur d'évaluation<br/>1 run actif, fixed-date, judge sans outils"]
    E <--> ED[("DB Évaluations")]
    E --> S["Snapshot métier figé 3 mois<br/>LLM dédié / outils read-only"]
  end
  subgraph GIT["GitOps"]
    G["Git — main<br/>system-prompt.md + skills"]
    C["CI statique — lint"]
    G -->|PR| C
    C -->|Check OK| G
  end
  G -->|Sync main| P
  G -->|Sync main| E
  E -->|PR + ai-evals status| G
  E -->|Métriques| O["Observabilité<br/>scores / succès / latence / alertes"]
```

Source : `IMG_8739.webp` (nom cible : `images/01-architecture.webp`).

## 2. Parcours administrateur

```mermaid
flowchart TD
  subgraph EXP["Phase 1 — Playground à chaud"]
    A["Éditer prompt et skills"] --> B["Envoyer message + overrides"]
    B --> C["Exécution isolée et streaming"]
    C -->|Itération| A
  end
  subgraph TEST["Phase 2 — Lancer les tests"]
    D["Bouton 1 : Lancer les tests"] --> E["Campagne asynchrone sur snapshot<br/>Hash du contenu"]
    E --> F["Assertions déterministes + LLM juge"]
    F --> G["Rapport, PASS/FAIL et métriques"]
  end
  subgraph RELEASE["Phase 3 — Ouvrir la PR"]
    H["Bouton 2 : Ouvrir la PR"] --> I["Vérifier hash / run validé"]
    I --> J["Branche, commit, PR et ai-evals"]
    J --> K["CI statique"]
    K --> L["Revue + 2 checks OK + merge main"]
    L --> M["Synchroniser les pods"]
  end
  C --> D
  G --> H
  M --> N["Campagnes planifiées sur main"]
  N --> O["Dashboards, tendances et alertes"]
```

Source : `IMG_8740.PNG` (nom cible : `images/02-admin-workflow.png`).

## 3. Parcours utilisateur

```mermaid
flowchart TD
  subgraph DEFAULT["Agent par défaut"]
    A["Message utilisateur"] --> B["Lire cache : prompt officiel + catalogue"]
    B --> C["Exécution LLM + skills + outils"]
    C --> D["Streaming + historique DB"]
  end
  subgraph CUSTOM["Agent personnalisé"]
    E["Créer / éditer nom, instructions, préférences"] --> F[("custom_agents — DB Production")]
    G["Message avec agentId"] --> H["Résoudre configuration et assembler<br/>prompt officiel + skills + additional_instructions"]
    F --> H
    H --> I["LLM et streaming"]
  end
```

Source : `IMG_8741.PNG` (nom cible : `images/03-user-workflow.png`).

**Limite :** la priorité du prompt officiel est une intention de conception et non une garantie de sécurité. Les autorisations doivent être contrôlées côté serveur.
