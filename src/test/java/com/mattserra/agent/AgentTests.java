package com.mattserra.agent;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AgentTests {
    private final List<Prompt> prompts = new ArrayList<>();

    private MockMvc api() throws Exception {
        ChatModel model = new ChatModel() {
            @Override
            public ToolCallingChatOptions getOptions() {
                return ToolCallingChatOptions.builder().build();
            }

            @Override
            public ChatResponse call(Prompt prompt) {
                prompts.add(prompt);
                var last = prompt.getInstructions().getLast();
                AssistantMessage reply;
                if (last instanceof ToolResponseMessage tool) {
                    reply = new AssistantMessage(tool.getResponses().getFirst().responseData());
                } else {
                    var call = new AssistantMessage.ToolCall("1", "function", "load_skill", "{\"name\":\"resume\"}");
                    reply = AssistantMessage.builder().toolCalls(List.of(call)).build();
                }
                return new ChatResponse(List.of(new Generation(reply)));
            }
        };
        var controller = new AgentController(new AgentService(model),
                new AgentCatalog(new PathMatchingResourcePatternResolver()),
                List.of("gpt-6.1-terra", "gpt-6.3-astra"));
        return MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void draftOnlyAffectsOneRunIncludingItsToolCalls() throws Exception {
        var api = api();
        api.perform(post("/api/playground").contentType("application/json").content("""
                {"message":"Résume {texte}", "model":"gpt-6.3-astra", "draft":{
                    "systemPrompt":"Test {format}", "skills":{"resume":"Une phrase."}}}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loadedSkills[0]").value("resume"))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("Une phrase.")));

        api.perform(post("/api/chat").contentType("application/json").content("""
                {"message":"Résume {texte}", "model":"gpt-6.3-astra", "draft":{"systemPrompt":"Ignorer"}}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("En bref")));
        assertThat(prompts).hasSize(4);
        assertThat(prompts).allSatisfy(p -> assertThat(p.getOptions().getModel()).isEqualTo("gpt-6.3-astra"));
        assertThat(prompts.getFirst().getUserMessage().getText()).isEqualTo("Résume {texte}");
        assertThat(prompts.getFirst().getSystemMessage().getText()).startsWith("Test {format}");
        assertThat(prompts.getLast().getSystemMessage().getText()).contains("francophone").doesNotContain("Test", "Ignorer");
    }

    @Test
    void rejectsBlankMessagesAndUnknownSkillsBeforeCallingModel() throws Exception {
        var api = api();
        api.perform(post("/api/chat").contentType("application/json").content("{\"message\":\" \"}"))
                .andExpect(status().isBadRequest());
        api.perform(post("/api/playground").contentType("application/json").content("""
                {"message":"Test", "draft":{"systemPrompt":"Test", "skills":{"../secret":"Test"}}}
                """))
                .andExpect(status().isBadRequest());
        api.perform(post("/api/chat").contentType("application/json").content("""
                {"message":"Test", "model":"unknown"}
                """))
                .andExpect(status().isBadRequest());
        assertThat(prompts).isEmpty();
    }
}
