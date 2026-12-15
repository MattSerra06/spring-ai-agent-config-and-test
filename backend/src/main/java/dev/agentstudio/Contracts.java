package dev.agentstudio;

import static com.networknt.schema.SpecificationVersion.DRAFT_2020_12;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import tools.jackson.databind.JsonNode;

/** Local JSON Schema 2020-12 contracts for the catalog and the runtime. */
public final class Contracts {
    private static final Schema META_SCHEMA = SchemaRegistry.withDefaultDialect(DRAFT_2020_12)
        .getSchema(SchemaLocation.of(DRAFT_2020_12.getDialectId()));
    private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(DRAFT_2020_12,
        builder -> builder.schemaLoader(loader -> loader.fetchRemoteResources(false).block(uri -> true)));

    private Contracts() {}

    public static void validateSchema(JsonNode schema) {
        if (schema == null || !schema.isObject()) {
            throw new IllegalArgumentException("Un schéma JSON est requis.");
        }
        if (schema.has("$schema") && !DRAFT_2020_12.getDialectId().equals(schema.get("$schema").asString())) {
            throw new IllegalArgumentException("Utilisez JSON Schema 2020-12.");
        }
        check(META_SCHEMA, schema);
        compile(schema);
    }

    private static Schema compile(JsonNode schema) {
        try {
            var compiled = REGISTRY.getSchema(schema);
            compiled.initializeValidators();
            return compiled;
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("Schéma JSON invalide : " + error.getMessage(), error);
        }
    }

    public static void validate(JsonNode schema, JsonNode value) {
        check(compile(schema), value);
    }

    private static void check(Schema schema, JsonNode value) {
        if (value == null) throw new IllegalArgumentException("Valeur JSON manquante.");
        var errors = schema.validate(value);
        if (!errors.isEmpty()) throw new IllegalArgumentException(errors.getFirst().toString());
    }
}
