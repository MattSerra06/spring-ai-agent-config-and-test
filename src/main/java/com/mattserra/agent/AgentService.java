package com.mattserra.agent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.model.ModelEvent.ModelFrameEvent;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.frame.ChatModelFrame.TextDelta;
import org.springframework.ai.chat.prompt.Prompt;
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

    Reply run(AgentConfig config, String message, String modelName) {
        var tools = new SkillTools(config.skills());
        var result = ChatClientAgent.of(client(config.systemPrompt(), tools, modelName)).result(message);
        return new Reply(result.output(), List.copyOf(tools.loaded));
    }

    private ChatClient client(String system, SkillTools tools, String modelName) {
        var builder = ChatClient.builder(model).defaultTemplateRenderer(new NoOpTemplateRenderer());
        if (modelName != null) {
            builder.defaultOptions(model.getOptions().mutate().model(modelName));
        }
        if (!tools.skills.isEmpty()) {
            builder.defaultTools(tools);
        }
        return builder.defaultSystem(system + "\nCompétences disponibles via load_skill : "
                + String.join(", ", tools.skills.keySet())).build();
    }

    @FunctionalInterface
    interface TextSink {
        void send(String delta) throws IOException;
    }

    Reply stream(AgentConfig config, ChatStore.Profile profile, List<ChatStore.Turn> history,
                 String question, String modelName, TextSink sink) throws IOException, InterruptedException {
        var skills = new TreeMap<>(config.skills());
        String system = config.systemPrompt();
        if (profile != null) {
            skills.keySet().retainAll(profile.skills());
            system += "\nPréférences utilisateur, sous réserve des règles précédentes :\n" + profile.instructions();
        }
        var tools = new SkillTools(skills);
        var client = client(system, tools, modelName);
        var agent = ChatClientAgent.builder(client).promptInput().build();
        var messages = new ArrayList<Message>();
        for (var turn : history.subList(Math.max(0, history.size() - 20), history.size())) {
            messages.add(new UserMessage(turn.question()));
            messages.add(new AssistantMessage(turn.answer()));
        }
        messages.add(new UserMessage(question));
        try (var run = agent.run(new Prompt(messages))) {
            var events = run.events();
            while (events.receiveNext()) {
                var event = events.next();
                if (event instanceof ModelFrameEvent frame && frame.frame() instanceof TextDelta delta) {
                    sink.send(delta.text());
                }
                if (event instanceof RunCompletedEvent done && done.result().output() instanceof String answer) {
                    return new Reply(answer, List.copyOf(tools.loaded));
                }
            }
        }
        throw new IOException("Réponse incomplète");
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
