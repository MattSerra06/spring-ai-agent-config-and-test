# Conversation review — Agent configuration, skills and evaluation

**Date:** 11 December 2026  
**Scope:** review of three architecture screenshots provided by the user. This is a faithful structured restatement of the conversation, not a verbatim transcript; visual UI elements have been converted to Markdown and the three source diagrams are indexed separately.

## User

The user provided three French diagrams:

1. Gestion des Prompts, Skills & Évaluations IA — overall architecture.
2. Parcours Admin — Playground, 2 Boutons, Eval isolé & GitOps.
3. Parcours Utilisateur — Agent par défaut & Agent personnalisé.

Question: **“What can you tell me about this?”**

## Assistant — Architecture interpretation

The diagrams describe a production-oriented architecture for managing LLM prompts, skills, custom agents, automated evaluations and controlled deployments through GitOps. It combines LLMOps, GitOps, agent orchestration, AI evaluation and governance. The infrastructure view, administrator journey and user journey are complementary.

The most important decision is separating production from experimentation. Production serves user conversations with live business data, real time, its own LLM quota, authorized tools and approved configuration. Evaluation runs a playground and automated testing using experimental overrides, a frozen snapshot, configurable fixed clock, dedicated quota and read-only tools. Git stores the official system prompt and skill files, synchronized to an in-memory catalogue; skills can be loaded dynamically with `load_skill(name)`. This is a modular agent rather than a monolithic prompt.

## Assistant — Administrator experience

The administrator workflow treats prompt engineering as a software development lifecycle without exposing all Git complexity to the admin. First experiment in a visual editor without a branch; then run scenarios on the frozen dataset, record a result bound to a content hash, open a pull request with the report and commit status, merge after required checks and sync the pods; finally monitor the approved configuration over time.

The two buttons are **Lancer les tests** and **Ouvrir la PR**. The first runs the full evaluation campaign; the second submits the tested configuration. The hash is intended to prevent changes after testing from reusing an old successful result. Required checks are static lint (Markdown/YAML/naming) and `ai-evals` (behavioral results). The dedicated evaluation service reports the status through Git; CI runners need neither business DB nor LLM access.

## Assistant — End-user experience

The default assistant uses official system prompt, official skills and live authorized business tools. A custom agent adds user instructions and model/skill preferences stored in production DB, without requiring Git or deployment for each personal configuration.

Conceptually the system combines official foundation (global behavior and rules), capabilities (skills and tools), and personalization (tone, format, context). This resembles a centrally governed assistant with user-created custom GPTs. The official configuration should remain protected from edits by end users.

## Assistant — Strong design decisions

The review praised Git auditability and rollback, dedicated eval environment and quota, hot overrides, content-hash integrity, frozen data and clock, static CI, dynamic skill loading, scheduled evals, and pragmatic DB-backed personal configurations. Prompts can alter application behavior as significantly as code, so version control, regression testing and release governance make sense.

## Assistant — Challenges and improvements

**A. Prompt hierarchy is not a security boundary.** Delimiting lower-priority instructions does not guarantee resistance to conflicts or injection. Authorization, tool allowlists, tenant isolation, parameter validation and business rules must be enforced outside the LLM.

**B. Frozen data does not guarantee reproducibility.** Model updates, nondeterministic inference, sampling, evaluation judge changes and tool/retrieval implementation changes can affect outputs. Record full evaluation configuration, not just prompt hash.

**C. The evaluation judge needs evaluation.** LLM judges can exhibit bias and inconsistent scoring. Calibrate with human-annotated reference datasets, version judge prompts, use explicit rubrics and measure human/judge agreement.

**D. Deployment needs more detail.** Synchronization across replicas may produce partial updates or inconsistent versions. Prefer immutable versioned configuration bundles with atomic activation and consider conversation-level version consistency.

**E. The Git status must cover the exact effective configuration.** If `main` changes after evaluation, independently successful changes can interact badly. Test the effective inherited configuration and relevant base revision; ensure the status applies to the actual evaluated SHA/configuration.

**F. Monitoring should include production quality.** Stable scheduled evals detect some drift, not necessarily changes in actual user behavior, live data or tool failures. Separate pre-release evaluations, scheduled baseline evaluations and production observability.

## Assistant — Qualitative assessment

The original response offered subjective, illustrative architecture ratings (not empirical measurements): separation 9/10, prompt lifecycle 9/10, admin experience 9/10, evaluation strategy 8/10, deployment governance 8/10, security guarantees 6/10, production observability 6/10.

The proposal is more extensive than a simple chatbot integration and may suit a company with proprietary business data, specialized capabilities, non-developer administrators and change-management requirements. The scores are not an audit or benchmark.

## Assistant — Potential future capabilities

Model routing, fallbacks and cost management; role-based access to skills/tools; canary and automatic rollback; evaluation dataset lifecycle; distributed tracing; adversarial/prompt-injection tests; skill dependencies/versioning; data privacy, retention and snapshot anonymization. These could be introduced incrementally.

## Assistant — Conclusion

An evaluation-driven, GitOps-governed, skill-based enterprise AI platform with isolated experimentation and controlled personalization. The central loop is Experiment → Evaluate → Approve → Deploy → Monitor → Improve.

AI behavior should be versioned, tested, approved, deployed and monitored with the same engineering discipline as traditional software. The assessment was based only on architectural diagrams; actual security, isolation and reproducibility remain to be verified against code and infrastructure.

## User — Follow-up

On 12 December 2026, the user asked to document this conversation, include the screenshots and a summary, and commit the material into the GitHub repository `spring-ai-agent-config-and-test`.

The [technical summary](architecture-summary.md) captures the design and review recommendations in French. The [diagram index](diagrams.md) provides text-based versions and identifies the original screenshots.
