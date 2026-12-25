/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.mcp;

import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Contract tests for self-documenting MCP resources to prevent duplicate table
 * rows, stale type IDs, and catalog-to-documentation drift.
 */
class McpReferenceContractTest {

    private static String readResource(String uri) {
        List<SyncResourceSpecification> all = McpResources.all();
        for (SyncResourceSpecification spec : all) {
            if (uri.equals(spec.resource().uri())) {
                McpSchema.ReadResourceResult res = spec.readHandler().apply(null, null);
                McpSchema.TextResourceContents text = (McpSchema.TextResourceContents) res.contents().get(0);
                return text.text();
            }
        }
        return null;
    }

    @Test
    void controlBlocksReferenceTableHasNoDuplicateTypeIdsAndMatchesCatalog() {
        String doc = readResource("gecko://reference/control-blocks");
        assertNotNull(doc, "gecko://reference/control-blocks resource missing");

        // Parse rows of the form: | NAME | 1063 | ...
        Pattern rowPattern = Pattern.compile("^\\|\\s*([A-Z0-9_]+)\\s*\\|\\s*(\\d+)\\s*\\|", Pattern.MULTILINE);
        Matcher matcher = rowPattern.matcher(doc);
        Map<Integer, String> seenIds = new HashMap<>();
        while (matcher.find()) {
            String name = matcher.group(1);
            int id = Integer.parseInt(matcher.group(2));
            String prev = seenIds.put(id, name);
            if (prev != null) {
                fail("Duplicate type ID " + id + " in gecko://reference/control-blocks: " + prev + " and " + name);
            }
        }
        assertTrue(seenIds.size() >= 60, "Expected full control-blocks table, parsed only " + seenIds.size());

        // Every executable catalog control block (typeNumber >= 1000) must be listed with the same ID.
        for (ComponentCatalog.ComponentDef def : ComponentCatalog.all().values()) {
            if (def.typeNumber() >= 1000 && def.typeNumber() < 2000) {
                assertTrue(seenIds.containsKey(def.typeNumber()),
                        "Catalog control block " + def.id() + " (typ " + def.typeNumber()
                                + ") is missing from gecko://reference/control-blocks");
            }
        }

        // Regression check for LK_INV_AVG renumbering (53 -> 54).
        assertFalse(doc.contains("AVG_INVERTER` (`53`"), "Stale AVG_INVERTER type 53 found in control-blocks doc");
        assertEquals(54, ComponentCatalog.get("AVG_INVERTER").typeNumber());
    }
}
