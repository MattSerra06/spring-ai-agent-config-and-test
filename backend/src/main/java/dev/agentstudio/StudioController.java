package dev.agentstudio;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Consumer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
class StudioController {
    private final GitCatalog catalog;
    private final AgentRuntime runtime;
    private final EvaluationService evaluations;

    StudioController(GitCatalog catalog, AgentRuntime runtime, EvaluationService evaluations) {
        this.catalog = catalog;
        this.runtime = runtime;
        this.evaluations = evaluations;
    }

    @GetMapping("/admin/v1/catalog")
    Definition.Snapshot snapshot() {
        return catalog.current();
    }

    @PostMapping("/admin/v1/reload")
    Definition.Snapshot reload() {
        return catalog.reload();
    }

    @GetMapping("/admin/v1/history")
    List<GitCatalog.Commit> history() {
        return catalog.history();
    }

    @GetMapping("/admin/v1/editor/{id}")
    AgentRuntime.Configuration configuration(@PathVariable String id, @RequestParam String revision) {
        var snapshot = catalog.current();
        if (!snapshot.revision().equals(revision)) throw new Playground.Conflict();
        return runtime.configuration(snapshot, id);
    }

    @PostMapping("/admin/v1/editor/{id}/preview")
    AgentRuntime.Configuration preview(@PathVariable String id, @RequestBody Playground.Draft draft) {
        var snapshot = catalog.current();
        return runtime.configuration(Playground.prepare(snapshot, id, draft), id);
    }

    record Trial(Playground.Draft draft, JsonNode input) {}

    @PostMapping(value="/admin/v1/editor/{id}/test", headers="X-Studio-Stream=1")
    ResponseEntity<StreamingResponseBody> streamTrial(@PathVariable String id, @RequestBody Trial trial) {
        var snapshot = catalog.current();
        return stream(snapshot, Playground.prepare(snapshot, id, trial.draft()), id, trial.input());
    }

    @PostMapping(value="/api/v1/agents/{id}/invoke", headers="X-Studio-Stream=1")
    ResponseEntity<StreamingResponseBody> streamLive(@PathVariable String id, @RequestBody Input request) {
        var snapshot = catalog.current();
        return stream(snapshot, snapshot, id, request.input());
    }

    private static final JsonMapper JSON = new JsonMapper();

    private ResponseEntity<StreamingResponseBody> stream(Definition.Snapshot published, Definition.Snapshot effective,
                                                          String id, JsonNode input) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_NDJSON)
            .header("Cache-Control", "no-store, no-transform").header("X-Accel-Buffering", "no").body(out -> {
                Consumer<Map<String, ?>> send = event -> {
                    try {
                        out.write(JSON.writeValueAsBytes(event));
                        out.write('\n');
                        out.flush();
                    } catch (IOException closed) {
                        throw new UncheckedIOException(closed);
                    }
                };
                try {
                    var result = runtime.run(published, effective, id, input, send);
                    send.accept(Map.of("type","done","output",result.output(),"simulated",result.simulated(),
                        "trace",result.trace(),"revision",published.revision()));
                } catch (ModelFailure | IllegalArgumentException error) {
                    send.accept(Map.of("type","error","message",error.getMessage()));
                } catch (UncheckedIOException closed) {
                    throw closed.getCause();
                } catch (RuntimeException error) {
                    send.accept(Map.of("type","error","message","Exécution interrompue. Vérifiez la configuration de l’agent."));
                }
            });
    }

    @PostMapping("/admin/v1/editor/{id}/test")
    Definition.Result test(@PathVariable String id, @RequestBody Trial trial) {
        var snapshot = catalog.current();
        var draft = Playground.prepare(snapshot, id, trial.draft());
        return runtime.test(snapshot, draft, id, trial.input());
    }

    @ExceptionHandler(Playground.Conflict.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    Map<String, String> conflict() {
        return Map.of("message", "Le catalogue a changé. Actualisez la page avant de continuer.");
    }

    @GetMapping("/admin/v1/status")
    Map<String, Object> status() {
        return Map.of("simulated", runtime.simulated(), "judgeEnabled", evaluations.judgeEnabled(), "models", runtime.models());
    }

    @PostMapping("/admin/v1/evaluations/{id}")
    List<Definition.Check> evaluate(@PathVariable String id) {
        return evaluations.evaluate(catalog.current(), id);
    }

    record Input(JsonNode input) {}
    record Execution(UUID executionId, String agentId, String revision, boolean simulated, JsonNode output) {}

    @PostMapping("/api/v1/agents/{id}/invoke")
    Execution invoke(@PathVariable String id, @RequestBody Input request) {
        var snapshot = catalog.current();
        var result = runtime.invoke(snapshot, id, request.input(), null);
        return new Execution(UUID.randomUUID(), id, snapshot.revision(), result.simulated(), result.output());
    }

    @ExceptionHandler(ModelFailure.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    Map<String, String> modelError(ModelFailure error) {
        return Map.of("message", error.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String, String> invalid(IllegalArgumentException e) {
        return Map.of("message", String.valueOf(e.getMessage()));
    }
}
