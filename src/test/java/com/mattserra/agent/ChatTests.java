package com.mattserra.agent;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:chat", "app.users.alice=test",
        "spring.ai.openai.api-key=test"})
class ChatTests {
    private final Principal alice = () -> "alice";
    private final Principal bob = () -> "bob";
    private final List<Prompt> prompts = new ArrayList<>();
    private ChatController chat;

    @BeforeEach
    void setup(@Autowired AgentCatalog catalog, @Autowired ChatStore store, @Autowired ObjectMapper mapper) {
        ChatModel model = new ChatModel() {
            @Override
            public ToolCallingChatOptions getOptions() {
                return ToolCallingChatOptions.builder().build();
            }

            @Override
            public ChatResponse call(Prompt prompt) {
                throw new AssertionError("Streaming obligatoire");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                prompts.add(prompt);
                return Flux.just("Bon", "jour").map(text ->
                        new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
            }
        };
        chat = new ChatController(new AgentService(model), catalog, store, mapper, List.of("test", "gpt-6.3-astra"));
    }

    @Test
    void streamsAndRestoresHistoryOnlyForOwner() throws Exception {
        var profile = chat.save(alice, new ChatStore.Profile(null, "dev/revue", "Privé",
                "Réponds en espagnol", "test", List.of("checklist")));
        var response = new MockHttpServletResponse();
        var request = new ChatController.Request("Salut", "dev/revue", profile.id(), null, null);
        chat.chat(alice, request, response);
        assertThat(response.getContentAsString()).containsSubsequence(
                "\"delta\":\"Bon\"", "\"delta\":\"jour\"", "\"answer\":\"Bonjour\"");
        var id = chat.conversations(alice).getFirst().id();
        assertThat(chat.agents(bob)).isEmpty();
        assertThat(chat.conversations(bob)).isEmpty();
        assertThatThrownBy(() -> chat.save(bob, profile)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> chat.history(bob, id)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> chat.chat(bob, request, response)).isInstanceOf(ResponseStatusException.class);
        var next = new ChatController.Request("Suite", "dev/revue", profile.id(), id, "gpt-6.3-astra");
        assertThatThrownBy(() -> chat.chat(bob, next, response)).isInstanceOf(ResponseStatusException.class);
        chat.chat(alice, next, new MockHttpServletResponse());
        assertThat(chat.history(alice, id)).hasSize(2);
        assertThat(prompts).hasSize(2);
        assertThat(prompts.getFirst().getOptions().getModel()).isEqualTo("test");
        assertThat(prompts.getLast().getOptions().getModel()).isEqualTo("gpt-6.3-astra");
        assertThat(chat.agents(alice).getFirst().model()).isEqualTo("test");
        assertThat(prompts.getLast().getSystemMessage().getText()).contains("checklist", "espagnol");
        assertThat(prompts.getLast().getInstructions()).extracting(m -> m.getText())
                .endsWith("Salut", "Bonjour", "Suite");
    }

    @Test
    void restrictsSkillsToSelectedProject(@Autowired AgentCatalog catalog) {
        assertThat(catalog.get("dev/explication").skills()).isEmpty();
        assertThat(catalog.get("bureau/redaction").skills()).containsOnlyKeys("courriel");
        var wrong = new ChatStore.Profile(null, "dev/revue", "Test", "", "test", List.of("resume"));
        assertThatThrownBy(() -> chat.save(alice, wrong)).isInstanceOf(ResponseStatusException.class);
        assertThat(prompts).isEmpty();
    }
}
