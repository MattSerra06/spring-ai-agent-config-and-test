package dev.agentstudio;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.StringNode;

class PlaygroundTest {
    @Test void trialValidatesBothSidesOfItsOwnContract(@TempDir Path repo) throws Exception {
        var live = new GitCatalog("../catalog", repo.toString()).current();
        var runtime = new AgentRuntime("", "simple", "avancé");
        var json = new tools.jackson.databind.json.JsonMapper();
        String id = "finance.document-classifier";
        var input = json.readTree("""
            {"type":"object","required":["text","source"]}
            """);
        var output = json.readTree("""
            {"type":"object","properties":{"documentType":{"enum":["INVOICE"]}},"required":["documentType"],"additionalProperties":false}
            """);
        var draft = new Playground.Draft(live.revision(),"standard","Test",List.of(),List.of(),List.of(),input,output);
        var trial = Playground.prepare(live,id,draft);
        var invoice = json.createObjectNode().put("text","Facture à payer");
        assertThrows(IllegalArgumentException.class, () -> runtime.test(live,trial,id,invoice));
        assertEquals("INVOICE",runtime.invoke(live,id,invoice,null).output().get("documentType").asString());
        invoice.put("source","mail");
        assertEquals("INVOICE",runtime.test(live,trial,id,invoice).output().get("documentType").asString());
        invoice.put("text","Devis");
        assertThrows(IllegalArgumentException.class, () -> runtime.test(live,trial,id,invoice));
        assertThrows(IllegalArgumentException.class, () -> Playground.prepare(live,"platform.default",draft));
        assertThrows(IllegalArgumentException.class, () -> Playground.prepare(live,id,new Playground.Draft(
            live.revision(),"standard","Test",List.of(),List.of(),List.of(),null,
            json.createObjectNode().put("type","object").put("required",false))));
    }

    @Test void sourceBlocksAreOrderedEvenWhenTheTextIsIdentical(@TempDir Path repo) throws Exception {
        var catalog = new GitCatalog("../catalog", repo.toString());
        var live = catalog.current();
        var runtime = new AgentRuntime("", "simple", "avancé");
        var a = new Playground.Resource("shared.style", "Style clair", "", "Même texte\n\nDeuxième ligne");
        var b = new Playground.Resource("shared.fidelity", "Fidélité aux sources", "", a.content());
        var skill = new Playground.Resource("draft.skill-test", "Test", "Description", "Contenu sur demande");
        String id = "platform.default";
        var draft = new Playground.Draft(live.revision(), "standard", "Instructions", List.of(b,a), List.of(skill));
        var trial = Playground.prepare(live, id, draft);
        var cfg = runtime.configuration(trial, id);
        assertEquals(List.of(id,b.id(),a.id()),cfg.blocks().stream().map(AgentRuntime.PromptBlock::id).toList());
        assertEquals(List.of("agent","prompt","prompt"),cfg.blocks().stream().map(AgentRuntime.PromptBlock::kind).toList());
        assertEquals("Instructions\n\n" + b.content() + "\n\n" + a.content(), cfg.systemPrompt());
        assertEquals(live.items().get(id).delegates(),trial.items().get(id).delegates());
    }

    @Test void delegatePermissionsAreScopedToTheTrial(@TempDir Path repo) throws Exception {
        var catalog = new GitCatalog("../catalog",repo.toString());
        var live = catalog.current();
        var runtime = new AgentRuntime("", "simple", "avancé");
        String id = "platform.default";
        var child = "finance.analyst";
        var draft = new Playground.Draft(live.revision(),"standard","Test",List.of(),List.of(),List.of(child));
        var trial = Playground.prepare(live,id,draft);
        var result = runtime.test(live,trial,id,StringNode.valueOf(child));
        assertTrue(result.trace().contains("Simulation " + child));
        assertTrue(result.trace().contains("Prompt shared.fidelity"));
        assertFalse(runtime.invoke(live,id,StringNode.valueOf(child),null).trace().contains("Simulation " + child));
        var empty = Playground.prepare(live,id,new Playground.Draft(live.revision(),"standard","Test",List.of(),List.of(),List.of()));
        assertTrue(empty.items().get(id).delegates().isEmpty());
        assertFalse(runtime.test(live,empty,id,StringNode.valueOf("platform.writer")).trace().contains("Simulation platform.writer"));
        assertEquals(live,catalog.current());
        for (var invalid : List.of(List.of(id),List.of("missing.agent"),List.of(child,child),List.of("shared.style"))) {
            assertThrows(IllegalArgumentException.class, () -> Playground.prepare(live,id,
                new Playground.Draft(live.revision(),"standard","Test",List.of(),List.of(),invalid)));
        }
        assertThrows(IllegalArgumentException.class, () -> Playground.prepare(live,"platform.writer",
            new Playground.Draft(live.revision(),"standard","Test",List.of(),List.of(),List.of(id))));
    }

    @Test void trialUsesAnIsolatedCopyAndLoadsNewSkill(@TempDir Path repo) throws Exception {
        var catalog = new GitCatalog("../catalog", repo.toString());
        var live = catalog.current();
        var runtime = new AgentRuntime("", "simple", "avancé");
        String id = "platform.default";
        var original = runtime.configuration(live, id);
        assertEquals(live.items().get(id).content() + "\n\n" + live.items().get("shared.style").content(), original.systemPrompt());
        var style = new Playground.Resource("shared.style", "Style clair", "", "Texte privé");
        var skill = new Playground.Resource("draft.skill-test", "Test", "Tester", "Instructions privées");
        var draft = new Playground.Draft(live.revision(), "reasoning", "Test", List.of(style), List.of(skill));
        var trial = Playground.prepare(live, id, draft);
        var preview = runtime.configuration(trial, id);
        assertEquals("avancé", preview.model());
        assertEquals("Test\n\nTexte privé", preview.systemPrompt());
        var result = runtime.test(live, trial, id, StringNode.valueOf("draft.skill-test"));
        assertTrue(result.trace().contains("load_skill draft.skill-test"));
        assertThrows(IllegalArgumentException.class, () -> runtime.test(live, trial, id, null));
        assertEquals(original, runtime.configuration(catalog.current(), id));
        assertEquals(1, catalog.history().size());
        assertEquals(live, catalog.reload());
        assertThrows(Playground.Conflict.class, () -> Playground.prepare(live, id,
            new Playground.Draft("old", "standard", "Test", List.of(), List.of())));
        assertThrows(IllegalArgumentException.class, () -> Playground.prepare(live, id,
            new Playground.Draft(live.revision(), "standard", "Test", List.of(style,style), List.of())));
        assertThrows(IllegalArgumentException.class, () -> Playground.prepare(live, id,
            new Playground.Draft(live.revision(), "standard", "Test", List.of(), List.of(style))));
    }
}
