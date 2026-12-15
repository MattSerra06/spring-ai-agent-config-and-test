package dev.agentstudio;

import dev.agentstudio.Definition.Snapshot;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.DeserializationFeature;

@Service
public class GitCatalog {
    private final Path repo;
    private volatile Snapshot live;
    private final JsonMapper json = JsonMapper.builder()
        .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    public GitCatalog(@Value("${studio.seed:../catalog}") String seed,
                      @Value("${studio.repo:.studio/catalog}") String location) throws IOException {
        repo = Path.of(location).toAbsolutePath().normalize();
        Files.createDirectories(repo);
        if (!Files.exists(repo.resolve(".git"))) {
            try (var files = Files.list(repo)) {
                if (files.findAny().isPresent()) throw new IllegalStateException("Dossier catalogue non vide.");
            }
            Path root = Path.of(seed);
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".md")).toList()) {
                    Path target = repo.resolve(root.relativize(file));
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target);
                }
            }
            git("init", "-b", "main");
            git("add", ".");
            git("commit", "-m", "Catalogue initial");
        }
        reload();
    }

    private String git(String... args) {
        var cmd = new ArrayList<>(List.of("git", "-c", "user.name=Agent Studio", "-c",
            "user.email=studio@localhost", "-c", "commit.gpgSign=false"));
        cmd.addAll(List.of(args));
        try {
            var process = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
            var output = new String(process.getInputStream().readAllBytes(), UTF_8).stripTrailing();
            if (process.waitFor() != 0) throw new IllegalStateException(output);
            return output;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public Snapshot current() { return live; }
    public record Commit(String revision, String message, String date) {}

    public List<Commit> history() {
        return git("log", "-50", "--format=%H%x09%cI%x09%s", live.revision()).lines()
            .map(line -> line.split("\t", 3)).map(v -> new Commit(v[0], v[2], v[1])).toList();
    }

    private String path(Definition d) { return d.kind() + "s/" + d.id() + ".md"; }

    private Definition parse(String source) {
        String[] parts = source.replace("\r\n", "\n").split("(?m)^---\\n", 3);
        if (parts.length != 3 || !parts[0].isBlank()) throw new IllegalArgumentException("En-tête YAML manquant.");
        var opts = new LoaderOptions();
        opts.setAllowDuplicateKeys(false);
        Map<String,Object> fields = new Yaml(new SafeConstructor(opts)).load(parts[1]);
        fields.put("content", parts[2].strip());
        return json.convertValue(fields, Definition.class);
    }

    public synchronized Snapshot reload() {
        String revision = git("rev-parse", "HEAD");
        var items = new HashMap<String, Definition>();
        for (String file : git("ls-tree", "-r", "--name-only", revision, "agents", "prompts", "skills").lines().toList()) {
            if (!file.endsWith(".md")) continue;
            try {
                Definition item = parse(git("show", revision + ":" + file));
                if (!file.equals(path(item)) || items.put(item.id(), item) != null)
                    throw new IllegalArgumentException("Chemin ou identifiant incorrect.");
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(file + " : " + e.getMessage(), e);
            }
        }
        Snapshot next = new Snapshot(revision, items);
        validate(next);
        if (live != null) validateCompatibility(live, next);
        return live = next;
    }

    public void validateCompatibility(Snapshot previous, Snapshot next) {
        for (var old : previous.items().values()) {
            var d = next.items().get(old.id());
            if (d == null || !old.kind().equals(d.kind()) || !Objects.equals(old.mode(), d.mode())
                || !Objects.equals(old.inputSchema(), d.inputSchema()) || !Objects.equals(old.outputSchema(), d.outputSchema()))
                throw new IllegalArgumentException("Contrat incompatible : " + old.id());
        }
    }

    public void validate(Snapshot snapshot) {
        if (snapshot.items().isEmpty()) throw new IllegalArgumentException("Catalogue vide.");
        var done = new HashSet<String>();
        for (Definition d : snapshot.items().values()) {
            if (d.id() == null || d.id().length() > 120 || !d.id().matches("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)+")
                || d.kind() == null || !Set.of("agent","skill","prompt").contains(d.kind())
                || d.name() == null || d.name().isBlank() || d.name().length() > 120
                || d.description() != null && d.description().length() > 500
                || d.content() == null || d.content().isBlank())
                throw new IllegalArgumentException("Définition invalide : " + d.id());
            if ("agent".equals(d.kind())) {
                if (!("standard".equals(d.model()) || "reasoning".equals(d.model())))
                    throw new IllegalArgumentException("Modèle invalide.");
                if ("json".equals(d.mode())) {
                    Contracts.validateSchema(d.inputSchema());
                    Contracts.validateSchema(d.outputSchema());
                    for (var s : d.scenarios()) {
                        Contracts.validate(d.inputSchema(), s.input());
                        if (s.expected() != null && !s.expected().isNull()) Contracts.validate(d.outputSchema(), s.expected());
                    }
                } else if (!"chat".equals(d.mode())) throw new IllegalArgumentException("Mode invalide.");
            }
            visit(snapshot, d, new HashSet<>(), done);
        }
    }

    private void visit(Snapshot snapshot, Definition d, Set<String> stack, Set<String> done) {
        if (done.contains(d.id())) return;
        if (!stack.add(d.id())) throw new IllegalArgumentException("Cycle : " + d.id());
        Map.of("skill", d.skills(), "prompt", d.prompts(), "agent", d.delegates()).forEach((kind, ids) -> {
            for (String id : ids) {
                var target = snapshot.items().get(id);
                if (target == null || !kind.equals(target.kind())) throw new IllegalArgumentException("Référence invalide : " + id);
                visit(snapshot, target, stack, done);
            }
        });
        stack.remove(d.id());
        done.add(d.id());
    }

    public synchronized Snapshot publish(Definition item, String baseRevision) {
        if (!live.revision().equals(baseRevision) || !git("rev-parse", "HEAD").equals(baseRevision)
                || !git("status", "--porcelain").isBlank())
            throw new IllegalStateException("Le dépôt a changé. Vérifiez vos modifications et rechargez le catalogue.");
        Snapshot next = live.with(item);
        validate(next);
        validateCompatibility(live, next);
        Map<?,?> fields = json.convertValue(item, LinkedHashMap.class);
        fields.remove("content");
        fields.values().removeIf(Objects::isNull);
        var options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        String data = "---\n" + new Yaml(options).dump(fields) + "---\n\n" + item.content().strip() + "\n";
        String file = path(item);
        Path target = repo.resolve(file);
        try {
            if (Files.isSymbolicLink(target.getParent()) || Files.isSymbolicLink(target))
                throw new IllegalArgumentException("Lien symbolique interdit.");
            Files.createDirectories(target.getParent());
            Files.writeString(target, data);
            git("add", "--", file);
            git("commit", "-m", "Publication de " + item.id(), "--", file);
            return live = new Snapshot(git("rev-parse", "HEAD"), next.items());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
