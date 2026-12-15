package dev.agentstudio;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.model.MessageAggregator;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.openai.responses.OpenAiResponsesChatModel;
import org.springframework.ai.openai.responses.OpenAiResponsesChatOptions;
import org.springframework.ai.openai.responses.OpenAiResponsesMetadata;
import org.springframework.ai.template.NoOpTemplateRenderer;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;

@Service
public class AgentRuntime {
    private static final JsonMapper JSON = new JsonMapper();
    private final ChatModel provider;
    private final String standard;
    private final String reasoning;

    static final String STANDARD = "gpt-6.1-terra";
    static final String REASONING = "gpt-6.3-astra";

    @org.springframework.beans.factory.annotation.Autowired
    public AgentRuntime(@Value("${STUDIO_OPENAI_API_KEY:}") String key,
                        @Value("${STUDIO_MODEL_STANDARD:" + STANDARD + "}") String standard,
                        @Value("${STUDIO_MODEL_REASONING:" + REASONING + "}") String reasoning) {
        this(key, standard, reasoning, null);
    }

    AgentRuntime(String key, String standard, String reasoning, String baseUrl) {
        this.standard = standard;
        this.reasoning = reasoning;
        this.provider = key.isBlank() ? null : OpenAiResponsesChatModel.builder()
            .options(OpenAiResponsesChatOptions.builder().apiKey(key).baseUrl(baseUrl).model(standard)
                .timeout(Duration.ofSeconds(60)).maxRetries(0).build()).build();
    }

    public boolean simulated() { return provider == null; }

    Map<String,String> models() {
        return Map.of("standard", standard, "reasoning", reasoning);
    }

    record PromptBlock(String kind, String id, String name, String content) {}
    record Configuration(String model, String systemPrompt, Map<String,String> models, List<PromptBlock> blocks) {}

    Configuration configuration(Definition.Snapshot snapshot, String id) {
        var run = new Run(snapshot, snapshot, id);
        return run.configuration(run.require(id, "agent"), null);
    }

    public Definition.Result invoke(Definition.Snapshot snapshot, String agentId, JsonNode input, String additionalInstructions) {
        var run = new Run(snapshot, snapshot, agentId);
        var output = run.execute(agentId, input, additionalInstructions, List.of());
        return new Definition.Result(output, simulated(), List.copyOf(run.trace));
    }

    Definition.Result test(Definition.Snapshot published, Definition.Snapshot draft, String id, JsonNode input) {
        return run(published, draft, id, input, null);
    }

    Definition.Result run(Definition.Snapshot published, Definition.Snapshot draft, String id, JsonNode input,
                          Consumer<Map<String, ?>> events) {
        var run = new Run(published, draft, id, events);
        var output = run.execute(id, input, null, List.of());
        return new Definition.Result(output, simulated(), List.copyOf(run.trace));
    }

    private final class Run {
        final Definition.Snapshot snapshot;
        final Definition.Snapshot published;
        final String root;
        final List<String> trace = new ArrayList<>();
        final Consumer<Map<String, ?>> events;
        int calls;
        int rounds;
        int tools;

        Run(Definition.Snapshot published, Definition.Snapshot snapshot, String root) {
            this(published, snapshot, root, null);
        }

        Run(Definition.Snapshot published, Definition.Snapshot snapshot, String root, Consumer<Map<String, ?>> events) {
            this.events = events;
            this.published = published;
            this.snapshot = snapshot;
            this.root = root;
        }

        // Delegations always use the published resources, even when they share an ID with a draft.
        Definition resource(Definition owner, String id, String kind) {
            if (owner.id().equals(root)) return require(id, kind);
            var item = published.items().get(id);
            if (item == null || !kind.equals(item.kind())) throw new IllegalArgumentException("Référence invalide " + id);
            return item;
        }

        Definition require(String id, String kind) {
            var item = snapshot.items().get(id);
            if (item == null || !kind.equals(item.kind())) throw new IllegalArgumentException("Référence invalide " + id);
            return item;
        }

        JsonNode execute(String id, JsonNode input, String extra, List<String> parents) {
            if (parents.contains(id) || parents.size() > 1)
                throw new IllegalArgumentException("Seul l’agent principal peut déléguer une tâche à un autre agent.");
            var agent = require(id, "agent");
            boolean principal = parents.isEmpty();
            var delegates = principal ? agent.delegates() : List.<String>of();
            var path = new ArrayList<>(parents);
            path.add(id);
            boolean structured = "json".equals(agent.mode());
            if (structured) Contracts.validate(agent.inputSchema(), input);
            else if (input == null || !input.isString() || input.asString().isBlank())
                throw new IllegalArgumentException("Un message texte est requis.");
            trace.add((simulated() ? "Simulation " : "Agent ") + id);
            var config = configuration(agent, extra);
            int call = ++calls;
            if (events != null) events.accept(Map.of("type","start","call",call,"root",principal,
                "agent",id,"name",agent.name(),"model",config.model(),"icon",agent.icon() == null ? "bot" : agent.icon(),
                "task",principal ? "" : input,"mode",agent.mode()));

            List<ToolCallback> callbacks = new ArrayList<>();
            if (!agent.skills().isEmpty()) {
                // Advertise the allowed skills once, with the tool that loads their bodies.
                String choices = agent.skills().stream()
                    .map(skillId -> resource(agent, skillId, "skill"))
                    .map(skill -> skill.id() + " — " + skill.name() + " — " + skill.description())
                    .collect(Collectors.joining("\n"));
                callbacks.add(tool("load_skill", "Charge les instructions du skill adapté à la tâche. Choisis son identifiant parmi les suivants.\n" + choices,
                    "{\"type\":\"string\",\"enum\":" + JSON.writeValueAsString(agent.skills()) + "}", arg -> {
                        String skill = arg.asString();
                        if (!agent.skills().contains(skill)) throw new IllegalArgumentException("Compétence interdite.");
                        trace.add("load_skill " + skill);
                        var selected = resource(agent, skill, "skill");
                        if (events != null) events.accept(Map.of("type","skill","call",call,"id",skill,"name",selected.name()));
                        return selected.content();
                    }));
            }
            for (String delegate : delegates) {
                var child = require(delegate, "agent");
                String schema = "json".equals(child.mode()) ? child.inputSchema().toString() : "{\"type\":\"string\"}";
                callbacks.add(tool("agent_" + callbacks.size(), delegate + " — " + child.description(), schema,
                    arg -> execute(delegate, arg, null, path).toString()));
            }

            var options = OpenAiResponsesChatOptions.builder()
                .model(config.model())
                .parallelToolCalls(false).maxOutputTokens(4096).toolCallbacks(callbacks);
            if (structured) options.outputSchema(agent.outputSchema().toString());
            if (events != null) options.reasoningSummary("auto");
            ChatModel model = new ChatModel() {
                public OpenAiResponsesChatOptions getOptions() { return options.build(); }
                public ChatResponse call(Prompt prompt) {
                    if (++rounds > 12) throw new IllegalStateException("Limite de tours atteinte.");
                    if (!simulated()) return events == null ? provider.call(prompt) : streamTurn(prompt, call, rounds);
                    if (!structured && prompt.getInstructions().getLast() instanceof org.springframework.ai.chat.messages.UserMessage) {
                        for (String skill : agent.skills()) {
                            if (input.asString().contains(skill)) return requestTool("load_skill", skill);
                        }
                        for (int i = 0; i < delegates.size(); i++) {
                            String child = delegates.get(i);
                            if (input.asString().contains(child) && "chat".equals(require(child, "agent").mode()))
                                return requestTool("agent_" + (i + (agent.skills().isEmpty() ? 0 : 1)), input.asString());
                        }
                    }
                    var response = simulate(input, structured);
                    if (events != null) events.accept(Map.of("type","text","call",call,"round",rounds,"value",response.getResult().getOutput().getText()));
                    return response;
                }
            };
            var client = ChatClient.builder(model).defaultTemplateRenderer(new NoOpTemplateRenderer())
                .defaultSystem(config.systemPrompt()).build();
            String message = structured ? input.toString() : input.asString();
            try {
                String answer = ChatClientAgent.builder(client).name(id).build().result(message).output();
                if (answer == null || answer.isBlank()) throw new IllegalStateException();
                var output = structured ? JSON.readTree(answer) : StringNode.valueOf(answer);
                if (structured) Contracts.validate(agent.outputSchema(), output);
                if (events != null) events.accept(Map.of("type","finish","call",call,"output",output));
                return output;
            } catch (RuntimeException error) {
                if (events != null) events.accept(Map.of("type","failed","call",call));
                if (simulated()) throw error;
                throw ModelFailure.describe(config.model(), error);
            }
        }

        // Stream only displayable fields. Spring reassembles the full turn, including
        // tool calls and private provider state, for the regular ChatClientAgent loop.
        ChatResponse streamTurn(Prompt prompt, int call, int round) {
            var result = new AtomicReference<ChatResponse>();
            var chunks = provider.stream(prompt).doOnNext(chunk -> {
                if (chunk.getResult() == null) return;
                for (var part : chunk.getResult().getOutput().getParts()) {
                    if (part instanceof TextPart text && !text.text().isEmpty()) {
                        events.accept(Map.of("type","text","call",call,"round",round,"value",text.text()));
                    } else if (part instanceof ReasoningPart reasoning && reasoning.summary() != null && !reasoning.summary().isEmpty()) {
                        events.accept(Map.of("type","summary","call",call,"round",round,"value",reasoning.summary()));
                    }
                }
            });
            var terminal = new MessageAggregator().aggregate(chunks, result::set).blockLast();
            if (result.get() == null || terminal == null || terminal.getResult() == null ||
                    !"completed".equals(terminal.getResult().getMetadata().get(OpenAiResponsesMetadata.STATUS)))
                throw new IllegalStateException("Flux incomplet ou interrompu.");
            return result.get();
        }

        Configuration configuration(Definition agent, String extra) {
            var blocks = new ArrayList<PromptBlock>();
            blocks.add(new PromptBlock("agent", agent.id(), agent.name(), agent.content()));
            for (String prompt : agent.prompts()) {
                var part = resource(agent, prompt, "prompt");
                blocks.add(new PromptBlock("prompt", part.id(), part.name(), part.content()));
                trace.add("Prompt " + prompt);
            }
            if (extra != null && !extra.isBlank()) {
                if (!agent.personalizable()) throw new IllegalArgumentException("Personnalisation interdite.");
                blocks.add(new PromptBlock("preferences", agent.id(), "Préférences", "Préférences utilisateur secondaires\n" + extra));
            }
            String system = blocks.stream().map(PromptBlock::content).collect(Collectors.joining("\n\n"));
            return new Configuration(models().get(agent.model()), system, models(), List.copyOf(blocks));
        }

        ToolCallback tool(String name, String description, String schema, Function<JsonNode, String> action) {
            var definition = ToolDefinition.builder().name(name).description(description).inputSchema(
                "{\"type\":\"object\",\"properties\":{\"input\":" + schema
                + "},\"required\":[\"input\"],\"additionalProperties\":false}").build();
            return new ToolCallback() {
                public ToolDefinition getToolDefinition() { return definition; }
                public String call(String arguments) {
                    if (++tools > 8) throw new IllegalStateException("Limite d’outils atteinte.");
                    return action.apply(JSON.readTree(arguments).required("input"));
                }
            };
        }
    }

    private static ChatResponse requestTool(String name, String input) {
        var call = new AssistantMessage.ToolCall("simulation", "function", name,
            JSON.createObjectNode().put("input", input).toString());
        var message = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
        return new ChatResponse(List.of(new Generation(message)));
    }

    private static ChatResponse simulate(JsonNode input, boolean structured) {
        String answer = "Simulation locale · " + input.asString("");
        if (structured) {
            String text = input.path("text").asString("").toLowerCase(Locale.ROOT);
            String type = text.contains("facture") ? "INVOICE" : text.contains("devis") ? "QUOTE" : "OTHER";
            answer = JSON.createObjectNode().put("documentType", type).toString();
        }
        return new ChatResponse(List.of(new Generation(new AssistantMessage(answer))));
    }
}
