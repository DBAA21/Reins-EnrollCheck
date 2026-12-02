MATCH (c:RegulationChunk {pluginId: $pluginId})
RETURN count(c) AS chunks, count(DISTINCT c.passageId) AS passages
