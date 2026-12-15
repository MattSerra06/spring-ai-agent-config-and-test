package dev.agentstudio;

import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

public record Definition(
    String id, String kind, String name, String description, String icon,
    String content, String model, String mode, boolean personalizable,
    List<String> skills, List<String> prompts, List<String> delegates,
    JsonNode inputSchema, JsonNode outputSchema, List<Scenario> scenarios
) {
    public Definition {
        skills = skills == null ? List.of() : List.copyOf(skills);
        prompts = prompts == null ? List.of() : List.copyOf(prompts);
        delegates = delegates == null ? List.of() : List.copyOf(delegates);
        scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
    }

    public record Scenario(String name, JsonNode input, String contains, JsonNode expected, String criterion) {}
    public record Snapshot(String revision, Map<String, Definition> items) {
        public Snapshot { items = Map.copyOf(items); }
        public Snapshot with(Definition definition) {
            var next = new java.util.HashMap<>(items);
            next.put(definition.id(), definition);
            return new Snapshot(revision, next);
        }
    }
    public record Result(JsonNode output, boolean simulated, List<String> trace) {}
    public record Check(String agentId, String name, boolean passed, String detail,
                        JsonNode output, long durationMs, boolean simulated) {}
}
