package dev.agentstudio;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitCatalogTest {
    @Test void seedPublishAndRejectStale(@TempDir Path repo) throws Exception {
        var catalog = new GitCatalog("../catalog", repo.toString());
        var first = catalog.current();
        assertEquals(11, first.items().size());
        var item = new Definition("shared.example", "prompt", "Exemple", "Exemple", "pen", "Exemple",
            null, null, false, null, null, null, null, null, null);
        var next = catalog.publish(item, first.revision());
        assertNotEquals(first.revision(), next.revision());
        assertThrows(IllegalStateException.class, () -> catalog.publish(item, first.revision()));
        assertEquals(2, catalog.history().size());
        assertEquals(next, catalog.reload());
    }
}
