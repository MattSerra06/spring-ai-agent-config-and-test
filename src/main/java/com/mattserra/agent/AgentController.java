package com.mattserra.agent;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AgentController {
    private final AgentService agent;
    private final AgentCatalog catalog;

    private final List<String> models;

    AgentController(AgentService agent, AgentCatalog catalog, @Value("${app.models}") List<String> models) {
        this.models = models;
        this.agent = agent;
        this.catalog = catalog;
    }

    record Chat(String message, String base, String model) {}
    record Trial(String message, AgentConfig draft, String base, String model) {}

    @GetMapping("/config")
    AgentConfig config(@RequestParam(required = false) String base) {
        return catalog.get(base);
    }

    @PostMapping("/chat")
    AgentService.Reply chat(@RequestBody Chat request) {
        return agent.run(catalog.get(request.base()), requireMessage(request.message()), requireModel(request.model()));
    }

    @PostMapping("/playground")
    AgentService.Reply playground(@RequestBody Trial request) {
        if (request.draft() == null || !request.draft().skills().keySet().equals(catalog.get(request.base()).skills().keySet())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Catalogue de compétences invalide.");
        }
        return agent.run(request.draft(), requireMessage(request.message()), requireModel(request.model()));
    }

    private String requireModel(String model) {
        if (model != null && !models.contains(model)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Modèle indisponible");
        }
        return model;
    }

    private String requireMessage(String message) {
        if (message == null || message.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message vide.");
        }
        return message;
    }
}
