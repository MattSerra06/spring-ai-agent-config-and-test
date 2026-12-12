package com.mattserra.agent;

import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import com.mattserra.agent.ChatStore.Conversation;
import com.mattserra.agent.ChatStore.Profile;
import com.mattserra.agent.ChatStore.Turn;

@RestController
@RequestMapping("/api")
class ChatController {
    private final AgentService agent;
    private final AgentCatalog catalog;
    private final ChatStore store;
    private final ObjectMapper json;
    private final List<String> models;

    ChatController(AgentService agent, AgentCatalog catalog, ChatStore store,
                   ObjectMapper json, @Value("${app.models}") List<String> models) {
        this.agent = agent;
        this.catalog = catalog;
        this.store = store;
        this.json = json;
        this.models = models;
    }

    @GetMapping("/session")
    Map<String, Object> session(Principal user, CsrfToken token) {
        return Map.of("user", user.getName(), "csrf", token.getToken(), "models", models, "bases", catalog.keys());
    }

    @GetMapping("/agents")
    List<Profile> agents(Principal user) {
        return store.agents(user.getName());
    }

    @PostMapping("/agents")
    Profile save(Principal user, @RequestBody Profile profile) {
        var allowed = catalog.get(profile.base()).skills().keySet();
        if (profile.base() == null || profile.name() == null || profile.name().isBlank() || profile.name().length() > 100
                || profile.instructions() == null || profile.instructions().length() > 10000
                || profile.model() == null || !models.contains(profile.model()) || profile.skills() == null
                || profile.skills().stream().anyMatch(s -> s == null || !allowed.contains(s))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        boolean create = profile.id() == null;
        var saved = new Profile(create ? UUID.randomUUID() : profile.id(), profile.base(), profile.name().strip(),
                profile.instructions(), profile.model(), profile.skills().stream().distinct().toList());
        store.save(user.getName(), saved, create);
        return saved;
    }

    @GetMapping("/conversations")
    List<Conversation> conversations(Principal user) {
        return store.conversations(user.getName());
    }

    @GetMapping("/conversations/{id}")
    List<Turn> history(Principal user, @PathVariable UUID id) {
        store.conversation(user.getName(), id);
        return store.history(user.getName(), id);
    }

    record Request(String message, String base, UUID agentId, UUID conversationId, String model) {}

    @PostMapping(value = "/chat/stream", produces = "application/x-ndjson")
    void chat(Principal user, @RequestBody Request request, HttpServletResponse response) throws IOException {
        String owner = user.getName();
        String message = request.message();
        if (message == null || message.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String title = message.strip().lines().findFirst().orElseThrow();
        String base = request.base() == null ? AgentCatalog.DEFAULT : request.base();
        var chat = request.conversationId() == null
                ? new Conversation(UUID.randomUUID(), base, request.agentId(),
                        title.substring(0, Math.min(80, title.length())))
                : store.conversation(owner, request.conversationId());
        if ((request.agentId() != null && !request.agentId().equals(chat.agentId()))
                || (request.base() != null && !base.equals(chat.baseKey()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var profile = chat.agentId() == null ? null : store.agent(owner, chat.agentId());
        var config = catalog.get(chat.baseKey());
        if (profile != null && !profile.base().equals(chat.baseKey())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String model = request.model();
        if (model == null && profile != null) {
            model = profile.model();
        }
        if (model != null && !models.contains(model)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Modèle indisponible");
        }
        List<Turn> history = request.conversationId() == null ? List.of() : store.history(owner, chat.id());
        response.setContentType("application/x-ndjson");
        try {
            var reply = agent.stream(config, profile, history, message, model,
                    delta -> write(response, Map.of("delta", delta)));
            store.append(owner, chat, history.size(), new Turn(message, reply.answer()));
            write(response, Map.of("conversationId", chat.id(), "answer", reply.answer(),
                    "loadedSkills", reply.loadedSkills()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } catch (RuntimeException e) {
            write(response, Map.of("error", "Réponse interrompue. Rechargez la conversation."));
        }
    }

    private void write(HttpServletResponse response, Object event) throws IOException {
        var out = response.getOutputStream();
        out.write(json.writeValueAsBytes(event));
        out.write('\n');
        response.flushBuffer();
    }
}
