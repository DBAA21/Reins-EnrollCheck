MATCH (c:RegulationChunk {pluginId: $pluginId})
RETURN c.chunkId AS chunkId, c.passageId AS passageId
ORDER BY chunkId
