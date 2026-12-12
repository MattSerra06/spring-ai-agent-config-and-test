package com.mattserra.agent;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
class AgentCatalog {
    private static final Pattern PATH = Pattern.compile(
            "/projects/([a-z0-9-]+)/agents/([a-z0-9-]+)/(system-prompt.md|skills/([a-z0-9-]+)/SKILL.md)$");
    static final String DEFAULT = "bureau/synthese";
    private final Map<String, AgentConfig> configs = new TreeMap<>();

    AgentCatalog(ResourcePatternResolver resolver) throws IOException {
        for (var prompt : resolver.getResources("classpath:projects/*/agents/*/system-prompt.md")) {
            var match = PATH.matcher(prompt.getURL().getPath());
            if (!match.find()) {
                throw new IOException("Chemin d’agent invalide : " + prompt);
            }
            String project = match.group(1);
            String name = match.group(2);
            var skills = new TreeMap<String, String>();
            String pattern = "classpath:projects/" + project + "/agents/" + name + "/**/SKILL.md";
            for (var file : resolver.getResources(pattern)) {
                var skill = PATH.matcher(file.getURL().getPath());
                if (!skill.find()) {
                    throw new IOException("Chemin de compétence invalide : " + file);
                }
                skills.put(skill.group(4), file.getContentAsString(UTF_8));
            }
            configs.put(project + "/" + name, new AgentConfig(prompt.getContentAsString(UTF_8), skills));
        }
        if (!configs.containsKey(DEFAULT)) {
            throw new IOException("Agent par défaut introuvable : " + DEFAULT);
        }
    }

    Set<String> keys() {
        return configs.keySet();
    }

    AgentConfig get(String key) {
        var config = configs.get(key == null ? DEFAULT : key);
        if (config == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return config;
    }
}
