package dev.agentstudio;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.StringNode;
import static org.junit.jupiter.api.Assertions.*;

class AgentRuntimeTest {
    private final AgentRuntime runtime = new AgentRuntime("", "standard", "reasoning");
    private final JsonMapper json = new JsonMapper();

    @Test
    void simulationRunsThroughChatClientAgent() {
        var chat = new Definition("test.chat","agent","Chat","","","Assistant","standard","chat",
            false,List.of(),List.of(),List.of(),null,null,List.of());
        var snapshot = new Definition.Snapshot("1", Map.of(chat.id(),chat));
        var input = StringNode.valueOf("Bonjour {exemple}");
        var result = runtime.invoke(snapshot,chat.id(),input,null);
        assertTrue(result.simulated());
        assertTrue(result.output().asString().contains(input.asString()));
        assertThrows(IllegalArgumentException.class, () -> runtime.invoke(snapshot,chat.id(),input,"Extra"));
    }

    @Test
    void skillIsActuallyLoaded() {
        var skill = new Definition("test.help","skill","Help","","","Help",null,null,false,null,null,null,null,null,null);
        var chat = new Definition("test.chat","agent","Chat","","","Assistant","standard","chat",
            false,List.of(skill.id()),List.of(),List.of(),null,null,List.of());
        var snapshot = new Definition.Snapshot("1", Map.of(chat.id(),chat,skill.id(),skill));
        var result = runtime.invoke(snapshot,chat.id(),StringNode.valueOf("Use test.help"),null);
        assertTrue(result.trace().contains("load_skill test.help"));
    }

    @Test
    void classifierValidatesBothContracts() {
        var agent = new Definition("test.classifier","agent","Classifier","","","Classifier","standard","json",
            false,List.of(),List.of(),List.of(),json.readTree("{\"type\":\"object\",\"required\":[\"text\"]}"),
            json.readTree("{\"type\":\"object\",\"required\":[\"documentType\"]}"),List.of());
        var snapshot = new Definition.Snapshot("1", Map.of(agent.id(),agent));
        assertThrows(IllegalArgumentException.class, () -> runtime.invoke(snapshot,agent.id(),json.readTree("{}"),null));
        var result = runtime.invoke(snapshot,agent.id(),json.readTree("{\"text\":\"Facture\"}"),null);
        assertEquals("INVOICE",result.output().get("documentType").asString());
    }
}
