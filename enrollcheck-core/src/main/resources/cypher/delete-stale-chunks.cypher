MATCH (c:RegulationChunk {pluginId: $pluginId})
WHERE NOT c.chunkId IN $chunkIds
DETACH DELETE c
