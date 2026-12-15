package dev.agentstudio;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;

class ModelRoutingTest {
    @Test void responsesApiUsesPublishedAndDraftModels(@TempDir Path repo) throws Exception {
        var requests = new LinkedBlockingQueue<String>();
        var lastRequest = new java.util.concurrent.atomic.AtomicReference<tools.jackson.databind.JsonNode>();
        var schemas = new LinkedBlockingQueue<tools.jackson.databind.JsonNode>();
        var answer = new java.util.concurrent.atomic.AtomicReference<>("OK");
        var status = new AtomicInteger(200);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var body = new JsonMapper().readTree(exchange.getRequestBody());
                lastRequest.set(body);
                String model = body.path("model").asString();
                requests.add(model);
                schemas.add(body.path("text").path("format").path("schema"));
                String payload = status.get() == 200 ? """
                    {"id":"resp_abc","object":"response","status":"completed","created_at":1234567890,
                    "model":"%s","output":[{"type":"message","id":"msg_test","status":"completed",
                    "role":"assistant","content":[{"type":"output_text","text":%s,"annotations":[]}]}],
                    "usage":{"input_tokens":10,"output_tokens":1,"total_tokens":11,
                    "input_tokens_details":{"cached_tokens":0},"output_tokens_details":{"reasoning_tokens":0}}}
                    """.formatted(model, StringNode.valueOf(answer.get()).toString()) : """
                    {"error":{"message":"secret-test","code":"invalid_api_key","type":"invalid_request_error"}}
                    """;
                byte[] result = payload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(status.get(),result.length);
                exchange.getResponseBody().write(result);
            }
        });
        server.start();
        try {
            var runtime = new AgentRuntime("test-only",AgentRuntime.STANDARD,AgentRuntime.REASONING,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            var live = new GitCatalog("../catalog",repo.toString()).current();
            String id = "finance.analyst";
            var input = StringNode.valueOf("test");
            assertEquals("OK",runtime.invoke(live,id,input,null).output().asString());
            assertEquals("gpt-6.3-astra",requests.remove());
            assertEquals("OK",runtime.invoke(live,"platform.default",input,null).output().asString());
            assertEquals("gpt-6.1-terra",requests.remove());
            var publishedSkill = live.items().get("shared.synthesis");
            assertSkillTool(lastRequest.get(), publishedSkill.id(), publishedSkill.description(), publishedSkill.content());
            var skill = new Playground.Resource("draft.skill-custom", "Vers", "Pour les poèmes", "Composer un quatrain");
            var draft = new Playground.Draft(live.revision(),"standard","Test",java.util.List.of(),java.util.List.of(skill));
            runtime.test(live,Playground.prepare(live,"platform.default",draft),"platform.default",input);
            assertEquals("gpt-6.1-terra",requests.remove());
            assertSkillTool(lastRequest.get(),skill.id(),skill.description(),skill.content());
            assertFalse(lastRequest.get().toString().contains(publishedSkill.id()));
            var trial = new Playground.Draft(live.revision(),"standard","Test",java.util.List.of(),java.util.List.of());
            runtime.test(live,Playground.prepare(live,id,trial),id,input);
            assertFalse(lastRequest.get().path("tools").toString().contains("load_skill"));
            assertEquals("gpt-6.1-terra",requests.remove());
            schemas.clear();
            var classifier="finance.document-classifier";
            var document=new JsonMapper().createObjectNode().put("text","Facture");
            answer.set("{\"documentType\":\"INVOICE\"}");
            runtime.invoke(live,classifier,document,null);
            assertEquals(live.items().get(classifier).outputSchema(),schemas.remove());
            var schema=new JsonMapper().readTree("""
                {"type":"object","properties":{"category":{"type":"string"}},"required":["category"],"additionalProperties":false}
                """);
            var custom=new Playground.Draft(live.revision(),"standard","Test",java.util.List.of(),java.util.List.of(),null,null,schema);
            answer.set("{\"category\":\"A\"}");
            var result=runtime.test(live,Playground.prepare(live,classifier,custom),classifier,document);
            assertEquals("A",result.output().get("category").asString());
            assertEquals(schema,schemas.remove());
            status.set(401);
            var failure = assertThrows(ModelFailure.class,()->runtime.invoke(live,id,input,null));
            assertTrue(failure.getMessage().contains("401"),failure.getMessage());
            assertFalse(failure.getMessage().contains("secret-test"));
        } finally {
            server.stop(0);
        }
    }
    private static void assertSkillTool(tools.jackson.databind.JsonNode request, String id, String description, String body) {
        var tool = request.path("tools").get(0);
        assertEquals("load_skill", tool.path("name").asString());
        assertTrue(tool.path("description").asString().contains(description));
        assertEquals(id, tool.at("/parameters/properties/input/enum/0").asString());
        assertFalse(request.path("input").toString().contains(description));
        assertFalse(request.path("instructions").toString().contains(description));
        assertFalse(request.toString().contains(body));
    }
}
