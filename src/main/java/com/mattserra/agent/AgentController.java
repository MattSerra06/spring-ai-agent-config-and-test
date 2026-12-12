package com.mattserra.agent;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AgentController {
    private final AgentService agent;
    private final AgentCatalog catalog;

    AgentController(AgentService agent, AgentCatalog catalog) {
        this.agent = agent;
        this.catalog = catalog;
    }

    record Chat(String message, String base) {}
    record Trial(String message, AgentConfig draft, String base) {}

    @GetMapping("/config")
    AgentConfig config(@RequestParam(required = false) String base) {
        return catalog.get(base);
    }

    @PostMapping("/chat")
    AgentService.Reply chat(@RequestBody Chat request) {
        return agent.run(catalog.get(request.base()), requireMessage(request.message()));
    }

    @PostMapping("/playground")
    AgentService.Reply playground(@RequestBody Trial request) {
        if (request.draft() == null || !request.draft().skills().keySet().equals(catalog.get(request.base()).skills().keySet())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Catalogue de compétences invalide.");
        }
        return agent.run(request.draft(), requireMessage(request.message()));
    }

    private String requireMessage(String message) {
        if (message == null || message.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message vide.");
        }
        return message;
    }
}
