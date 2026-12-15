package dev.agentstudio;

import dev.agentstudio.Definition.Check;
import dev.agentstudio.Definition.Scenario;
import dev.agentstudio.Definition.Snapshot;
import dev.agentstudio.ScenarioJudge.Verdict;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class EvaluationService {
    private final AgentRuntime runtime;
    private final Optional<ScenarioJudge> judge;

    @Autowired
    EvaluationService(AgentRuntime runtime, @Value("${STUDIO_OPENAI_API_KEY:}") String key,
                      @Value("${STUDIO_MODEL_JUDGE:}") String model,
                      @Value("${STUDIO_JUDGE_API:decisions}") String api) {
        this(runtime, ScenarioJudge.configure(key, model, api));
    }

    EvaluationService(AgentRuntime runtime, Optional<ScenarioJudge> judge) {
        this.runtime = runtime;
        this.judge = judge;
    }

    public boolean judgeEnabled() {
        return judge.isPresent();
    }

    public List<Check> evaluate(Snapshot snapshot, String targetId) {
        Set<String> selected = dependents(snapshot, targetId);
        return snapshot.items().values().stream()
                .filter(item -> item.kind().equals("agent") && selected.contains(item.id()))
                .sorted(Comparator.comparing(Definition::id))
                .flatMap(agent -> agent.scenarios().stream().map(scenario -> check(snapshot, agent.id(), scenario)))
                .toList();
    }

    // Follow references backwards so a shared dependency or a delegation cycle never duplicates a run.
    private Set<String> dependents(Snapshot snapshot, String targetId) {
        if (targetId == null || targetId.isBlank()) return snapshot.items().keySet();
        if (!snapshot.items().containsKey(targetId)) throw new IllegalArgumentException("Cible d’évaluation inconnue.");
        var reverse = new HashMap<String, List<String>>();
        for (var item : snapshot.items().values()) {
            Stream.of(item.skills(), item.prompts(), item.delegates()).flatMap(List::stream)
                    .forEach(id -> reverse.computeIfAbsent(id, ignored -> new ArrayList<>()).add(item.id()));
        }
        var pending = new ArrayDeque<String>();
        var selected = new HashSet<String>();
        pending.add(targetId);
        while (!pending.isEmpty()) {
            String id = pending.remove();
            if (selected.add(id)) pending.addAll(reverse.getOrDefault(id, List.of()));
        }
        return selected;
    }

    private Check check(Snapshot snapshot, String agentId, Scenario scenario) {
        long start = System.nanoTime();
        boolean simulated = runtime.simulated();
        JsonNode output = null;
        Verdict verdict;
        if (!present(scenario.contains()) && !expected(scenario.expected()) && !present(scenario.criterion())) {
            verdict = new Verdict(false, "Le scénario ne comporte aucune assertion.");
        } else if (present(scenario.criterion()) && !judgeEnabled()) {
            verdict = new Verdict(false, "Juge non configuré. Renseignez STUDIO_MODEL_JUDGE et STUDIO_OPENAI_API_KEY.");
        } else {
            try {
                var result = runtime.invoke(snapshot, agentId, scenario.input(), "");
                output = result.output();
                simulated = result.simulated();
                verdict = verify(scenario, output);
            } catch (RuntimeException error) {
                // Never include upstream error bodies, credentials or provider headers in persisted checks.
                verdict = new Verdict(false, output == null ? "Échec de l’exécution de l’agent." : "Échec du juge.");
            }
        }
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        return new Check(agentId, scenario.name(), verdict.passed(), verdict.detail(), output, elapsed, simulated);
    }

    private Verdict verify(Scenario scenario, JsonNode output) {
        if (output == null) return new Verdict(false, "L’agent n’a produit aucune réponse.");
        if (present(scenario.contains())) {
            String text = output.isString() ? output.asString() : output.toString();
            if (!text.toLowerCase(Locale.ROOT).contains(scenario.contains().toLowerCase(Locale.ROOT))) {
                return new Verdict(false, "Texte attendu absent « " + scenario.contains() + " ».");
            }
        }
        if (expected(scenario.expected()) && !scenario.expected().equals(output)) {
            return new Verdict(false, "JSON différent. Valeur attendue " + scenario.expected());
        }
        if (present(scenario.criterion())) {
            return judge.orElseThrow().assess(scenario.criterion(), scenario.input(), output);
        }
        return new Verdict(true, "Assertions vérifiées.");
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean expected(JsonNode value) {
        return value != null && !value.isNull() && (!value.isString() || present(value.asString()));
    }
}
