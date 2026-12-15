package dev.agentstudio;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;

class StreamingTest {
    private static final JsonMapper JSON = new JsonMapper();

    @Test void delegatedAgentKeepsSkillsButCannotDelegateAgain(@TempDir Path repo) throws Exception {
        var live = new GitCatalog("../catalog", repo.toString()).current();
        var runtime = new AgentRuntime("", "simple", "avancé");
        var draft = new Playground.Draft(live.revision(),"standard","Test",List.of(),List.of(),List.of("platform.default"));
        var prepared = Playground.prepare(live,"finance.analyst",draft);
        var input = StringNode.valueOf("platform.default platform.writer");
        var trial = runtime.test(live,prepared,"finance.analyst",input);
        assertTrue(trial.trace().contains("Simulation platform.default"));
        assertFalse(trial.trace().contains("Simulation platform.writer"));
        assertTrue(runtime.invoke(live,"platform.default",input,null).trace().contains("Simulation platform.writer"));
        var skills = runtime.test(live,prepared,"finance.analyst",StringNode.valueOf("platform.default shared.synthesis"));
        assertTrue(skills.trace().contains("load_skill shared.synthesis"));
    }

    @Test void responseStreamSeparatesNestedCallsAndOnlyExposesSummaries(@TempDir Path repo) throws Exception {
        var requests = new CopyOnWriteArrayList<JsonNode>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var body = JSON.readTree(exchange.getRequestBody());
                requests.add(body);
                int n = requests.size();
                var stream = new StringBuilder();
                String output;
                if (n == 1) {
                    output = """
                        {"type":"function_call","call_id":"call_1","id":"fc_1","name":"agent_0","arguments":"{\\"input\\":\\"Analyse\\"}","status":"completed"}
                        """.trim();
                } else {
                    String first = n == 2 ? "Détail" : "Bilan";
                    if (n == 2) {
                        stream.append("""
                            data: {"type":"response.reasoning_text.delta","item_id":"rs_1","output_index":0,"content_index":0,"delta":"PRIVATE","sequence_number":1}

                            data: {"type":"response.reasoning_summary_text.delta","item_id":"rs_1","output_index":0,"summary_index":0,"delta":"Résumé du modèle","sequence_number":2}

                            """);
                    }
                    stream.append("""
                        data: {"type":"response.output_text.delta","item_id":"msg_a","output_index":1,"content_index":0,"delta":"%s","sequence_number":3,"logprobs":[]}

                        data: {"type":"response.output_text.delta","item_id":"msg_a","output_index":1,"content_index":0,"delta":" final","sequence_number":4,"logprobs":[]}

                        """.formatted(first));
                    output = """
                        {"type":"message","id":"msg_a","status":"completed","role":"assistant","content":[{"type":"output_text","text":"%s final","annotations":[]}]}
                        """.formatted(first).trim();
                }
                stream.append("""
                    data: {"type":"response.output_item.done","item":%s,"output_index":%d,"sequence_number":5}

                    data: {"type":"response.completed","sequence_number":6,"response":{"id":"resp_%d","object":"response","status":"completed","created_at":1234567890,"model":"test","output":[%s],"usage":{"input_tokens":10,"output_tokens":1,"total_tokens":11,"input_tokens_details":{"cached_tokens":0},"output_tokens_details":{"reasoning_tokens":0}}}}

                    """.formatted(output,n == 1 ? 0 : 1,n,output));
                exchange.getResponseHeaders().set("Content-Type","text/event-stream");
                exchange.sendResponseHeaders(200,0);
                exchange.getResponseBody().write(stream.toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();
        try {
            var runtime = new AgentRuntime("test-only","test","test","http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            var live = new GitCatalog("../catalog", repo.toString()).current();
            var draft = new Playground.Draft(live.revision(),"standard","Test",List.of(),List.of(),List.of("platform.default"));
            var prepared = Playground.prepare(live,"finance.analyst",draft);
            var events = new ArrayList<Map<String,?>>();
            var result = runtime.run(live,prepared,"finance.analyst",StringNode.valueOf("Question"),events::add);
            assertEquals("Bilan final",result.output().asString());
            assertEquals(3,requests.size());
            assertTrue(requests.getFirst().path("stream").asBoolean());
            assertEquals("auto",requests.getFirst().at("/reasoning/summary").asString());
            assertTrue(requests.getFirst().path("tools").toString().contains("agent_0"));
            assertEquals(1,requests.get(1).path("tools").size());
            assertEquals("load_skill",requests.get(1).at("/tools/0/name").asString());
            assertTrue(requests.get(2).path("input").toString().contains("Détail final"));
            assertFalse(events.toString().contains("PRIVATE"));
            assertEquals(List.of("start","start","summary","text","text","finish","text","text","finish"),
                events.stream().map(e->e.get("type")).toList());
            assertEquals("Résumé du modèle",events.get(2).get("value"));
            assertEquals(2,events.get(3).get("call"));
            assertEquals("Détail",events.get(3).get("value"));
            assertEquals(1,events.get(6).get("call"));
        } finally { server.stop(0); }
    }
}
