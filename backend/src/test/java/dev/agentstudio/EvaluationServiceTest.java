package dev.agentstudio;

import dev.agentstudio.Definition.*;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.YesNoAnswer;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvaluationServiceTest {
    private final JsonMapper json = new JsonMapper();
    private final AgentRuntime runtime = mock(AgentRuntime.class);
    private final EvaluationService service = new EvaluationService(runtime, Optional.empty());
    private final Scenario text = new Scenario("Texte", json.readTree("\"Devis\""), "DEVIS", null, null);

    private Definition item(String id, String kind, List<String> skills, List<String> prompts,
                            List<String> delegates, Scenario... cases) {
        return new Definition(id, kind, id, "", "", "", "", "chat", false, skills, prompts,
                delegates, null, null, List.of(cases));
    }

    private Snapshot snapshot(Scenario... cases) {
        return new Snapshot("rev", Map.of("a", item("a", "agent", null, null, null, cases)));
    }

    @Test
    void includesOnlyDirectAndIndirectDependentsOnceInStableOrder() {
        var catalog = new Snapshot("rev", Map.of(
                "s", item("s", "skill", null, null, null),
                "p", item("p", "prompt", null, null, null),
                "a", item("a", "agent", List.of("s"), List.of("p"), null, text),
                "b", item("b", "agent", List.of("s"), null, List.of("a"), text),
                "c", item("c", "agent", null, null, null, text)));
        when(runtime.invoke(eq(catalog), anyString(), eq(text.input()), eq("")))
                .thenReturn(new Result(text.input(), true, List.of()));
        for (String id : List.of("s", "p", "a")) {
            assertThat(service.evaluate(catalog, id)).extracting(Check::agentId).containsExactly("a", "b");
        }
        assertThat(service.evaluate(catalog, null)).hasSize(3).allMatch(Check::passed);
        assertThatThrownBy(() -> service.evaluate(catalog, "unknown")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void comparesWholeJsonAndContinuesAfterErrorsWithoutLeakingMessages() {
        var expected = json.readTree("{\"a\":1,\"b\":2}");
        var test = new Scenario("JSON", text.input(), null, expected, null);
        var catalog = snapshot(test, test, test);
        when(runtime.invoke(catalog, "a", text.input(), ""))
                .thenThrow(new IllegalStateException("secret"))
                .thenReturn(new Result(json.readTree("{\"a\":1}"), false, List.of()))
                .thenReturn(new Result(json.readTree("{\"b\":2,\"a\":1}"), false, List.of()));
        var results = service.evaluate(catalog, "a");
        assertThat(results).extracting(Check::passed).containsExactly(false, false, true);
        assertThat(results.getFirst().detail()).doesNotContain("secret");
        assertThat(results.getLast().output()).isEqualTo(expected);
    }

    @Test
    void invalidOrUnconfiguredCasesSkipTheAgent() {
        var catalog = snapshot(new Scenario("vide", text.input(), " ", null, null),
                new Scenario("juge", text.input(), null, null, "Lisible"));
        assertThat(service.evaluate(catalog, "a")).noneMatch(Check::passed);
        verify(runtime, never()).invoke(any(), any(), any(), any());
        assertThat(ScenarioJudge.configure("key", "", "decisions")).isEmpty();
        assertThat(ScenarioJudge.configure("", "model", "responses")).isEmpty();
    }

    @Test
    void decisionUsesSpringAiProbabilityAndOnlyRunsAfterLocalChecks() {
        ScenarioJudge nativeJudge = ScenarioJudge.decisions(prompt -> DecisionResponse.builder(prompt)
                .answer("criterion", YesNoAnswer.builder().probability(0.9).build()).build());
        var test = new Scenario("juge", text.input(), "devis", null, "Lisible");
        var catalog = snapshot(test, test);
        when(runtime.invoke(catalog, "a", text.input(), ""))
                .thenReturn(new Result(json.readTree("\"Facture\""), false, List.of()))
                .thenReturn(new Result(text.input(), false, List.of()));
        var evaluator = new EvaluationService(runtime, Optional.of(nativeJudge));
        assertThat(evaluator.evaluate(catalog, "a")).extracting(Check::passed).containsExactly(false, true);
    }

    @Test
    void responsesJudgeRequiresAStrictBoolean() {
        for (String flag : List.of("true", "false", "\"true\"")) {
            var judge = ScenarioJudge.responses(prompt -> new ChatResponse(List.of(new Generation(
                    new AssistantMessage("{\"passed\":" + flag + ",\"reason\":\"avis\"}")))));
            assertThat(judge.assess("Lisible", text.input(), text.input()).passed()).isEqualTo(flag.equals("true"));
        }
    }
}
