package com.mattserra.agent;

import java.util.Map;

record AgentConfig(String systemPrompt, Map<String, String> skills) {
    AgentConfig {
        if (systemPrompt == null || systemPrompt.isBlank() || skills == null ||
                skills.values().stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("Le prompt et les compétences doivent contenir du texte.");
        }
        skills = Map.copyOf(skills);
    }

}
