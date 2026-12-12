package com.mattserra.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePatternResolver;

record AgentConfig(String systemPrompt, Map<String, String> skills) {
    AgentConfig {
        if (systemPrompt == null || systemPrompt.isBlank() || skills == null ||
                skills.values().stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("Le prompt et les compétences doivent contenir du texte.");
        }
        skills = Map.copyOf(skills);
    }

    static AgentConfig load(ResourcePatternResolver resolver) throws IOException {
        var skills = new TreeMap<String, String>();
        for (var file : resolver.getResources("classpath:skills/*/SKILL.md")) {
            String path = file.getURL().getPath();
            String name = path.substring(path.lastIndexOf("/skills/") + "/skills/".length(),
                    path.lastIndexOf('/'));
            skills.put(name, file.getContentAsString(StandardCharsets.UTF_8));
        }
        var prompt = new ClassPathResource("system-prompt.md");
        return new AgentConfig(prompt.getContentAsString(StandardCharsets.UTF_8), skills);
    }
}
