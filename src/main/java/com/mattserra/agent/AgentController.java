package com.mattserra.agent;

import java.io.IOException;

import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AgentController {
    private final AgentService agent;
    private final AgentConfig official;

    AgentController(AgentService agent, ResourcePatternResolver resolver) throws IOException {
        this.agent = agent;
        this.official = AgentConfig.load(resolver);
    }

    record Chat(String message) {}
    record Trial(String message, AgentConfig draft) {}

    @GetMapping("/config")
    AgentConfig config() {
        return official;
    }

    @PostMapping("/chat")
    AgentService.Reply chat(@RequestBody Chat request) {
        return agent.run(official, requireMessage(request.message()));
    }

    @PostMapping("/playground")
    AgentService.Reply playground(@RequestBody Trial request) {
        if (request.draft() == null || !request.draft().skills().keySet().equals(official.skills().keySet())) {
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
