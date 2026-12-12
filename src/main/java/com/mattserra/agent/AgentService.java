package com.mattserra.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.template.NoOpTemplateRenderer;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Service;

@Service
class AgentService {
    private final ChatModel model;

    AgentService(ChatModel model) {
        this.model = model;
    }

    record Reply(String answer, List<String> loadedSkills) {}

    Reply run(AgentConfig config, String message) {
        var tools = new SkillTools(config.skills());
        var client = ChatClient.builder(model)
                .defaultTemplateRenderer(new NoOpTemplateRenderer())
                .defaultSystem(config.systemPrompt() + "\nCompétences disponibles via load_skill : "
                        + String.join(", ", config.skills().keySet()))
                .defaultTools(tools)
                .build();
        var result = ChatClientAgent.of(client).result(message);
        return new Reply(result.output(), List.copyOf(tools.loaded));
    }

    static class SkillTools {
        private final Map<String, String> skills;
        private final List<String> loaded = new ArrayList<>();

        SkillTools(Map<String, String> skills) {
            this.skills = skills;
        }

        @Tool(name = "load_skill", description = "Charge les instructions d’une compétence par son nom exact.")
        public String loadSkill(String name) {
            if (!skills.containsKey(name)) {
                return "Compétence inconnue.";
            }
            loaded.add(name);
            return skills.get(name);
        }
    }
}
