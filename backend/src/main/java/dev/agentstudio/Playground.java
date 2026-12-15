package dev.agentstudio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** Builds a request-scoped snapshot. No draft can publish or replace a delegated agent. */
final class Playground {
    static final class Conflict extends IllegalStateException {}
    record Resource(String id, String name, String description, String content) {}
    record Draft(String revision, String model, String content, List<Resource> prompts, List<Resource> skills,
                 List<String> delegates, JsonNode inputSchema, JsonNode outputSchema) {
        Draft(String revision, String model, String content, List<Resource> prompts, List<Resource> skills,
              List<String> delegates) {
            this(revision, model, content, prompts, skills, delegates, null, null);
        }
        Draft(String revision, String model, String content, List<Resource> prompts, List<Resource> skills) {
            this(revision, model, content, prompts, skills, null);
        }
    }

    static Definition.Snapshot prepare(Definition.Snapshot published, String id, Draft draft) {
        if (draft == null || !published.revision().equals(draft.revision())) throw new Conflict();
        var agent = published.items().get(id);
        if (agent == null || !"agent".equals(agent.kind())) throw new IllegalArgumentException("Agent introuvable.");
        if (!"standard".equals(draft.model()) && !"reasoning".equals(draft.model()))
            throw new IllegalArgumentException("Modèle invalide.");
        var items = new HashMap<>(published.items());
        var prompts = resources(items, draft.prompts(), "prompt");
        var skills = resources(items, draft.skills(), "skill");
        // Legacy drafts inherit the published permissions. An explicit empty list revokes them all.
        var delegates = draft.delegates() == null ? agent.delegates() : draft.delegates();
        var seen = new HashSet<String>();
        for (String child : delegates) {
            if (child == null || !seen.add(child))
                throw new IllegalArgumentException("Agent délégué invalide ou en double.");
            checkDelegate(published, id, child, new HashSet<>());
        }
        if (!"json".equals(agent.mode()) && (draft.inputSchema() != null || draft.outputSchema() != null))
            throw new IllegalArgumentException("Cet agent attend un message texte.");
        var input = schema(draft.inputSchema(), agent.inputSchema(), "entrée");
        var output = schema(draft.outputSchema(), agent.outputSchema(), "sortie");
        items.put(id, new Definition(id, "agent", agent.name(), agent.description(), agent.icon(),
            text(draft.content(), 64000), draft.model(), agent.mode(), agent.personalizable(),
            skills, prompts, delegates, input, output, agent.scenarios()));
        return new Definition.Snapshot(published.revision(), items);
    }

    private static JsonNode schema(JsonNode override, JsonNode original, String side) {
        if (override == null || override.isNull() || override.equals(original)) return original;
        try {
            if (override.toString().length() > 64000 || !"object".equals(override.path("type").asString()))
                throw new IllegalArgumentException("Utilisez un schéma de type object de 64 000 caractères maximum.");
            Contracts.validateSchema(override);
            return override;
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Schéma (" + side + ") — " + error.getMessage(), error);
        }
    }

    private static void checkDelegate(Definition.Snapshot published, String root, String id, Set<String> seen) {
        if (!seen.add(id)) return;
        var child = published.items().get(id);
        if (child == null || !"agent".equals(child.kind()))
            throw new IllegalArgumentException("Agent délégué introuvable.");
        if (root.equals(id)) throw new IllegalArgumentException("Cette délégation créerait une boucle.");
        for (String next : child.delegates()) checkDelegate(published, root, next, seen);
    }

    private static List<String> resources(Map<String, Definition> items, List<Resource> links, String kind) {
        if (links == null || links.size() > 64) throw new IllegalArgumentException("Liste de ressources invalide.");
        var ids = new ArrayList<String>();
        for (var link : links) {
            if (link == null || link.id() == null || ids.contains(link.id()))
                throw new IllegalArgumentException("Ressource invalide ou en double.");
            var stored = items.get(link.id());
            if (stored == null) {
                if (!link.id().matches("draft[.]" + kind + "-[a-z0-9-]{1,70}"))
                    throw new IllegalArgumentException("Identifiant de brouillon invalide.");
            } else if (!kind.equals(stored.kind())) {
                throw new IllegalArgumentException("Type de ressource invalide.");
            }
            String name = stored == null ? text(link.name(), 120) : stored.name();
            String description = "skill".equals(kind) ? text(link.description(), 500) : "";
            items.put(link.id(), new Definition(link.id(), kind, name, description, null,
                text(link.content(), 64000), null, null, false, null, null, null, null, null, null));
            ids.add(link.id());
        }
        return ids;
    }

    private static String text(String value, int limit) {
        if (value == null || value.isBlank() || value.length() > limit)
            throw new IllegalArgumentException("Complétez les champs du brouillon et vérifiez leur longueur.");
        return value;
    }
}
