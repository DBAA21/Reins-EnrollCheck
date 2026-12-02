MATCH (r:Requirement)-[:CITES]->(c:RegulationChunk)
WHERE r.pluginId = $pluginId AND r.id IN $requirementIds
WITH c.passageId AS chunkId, head(collect(c)) AS n
RETURN chunkId, n.section AS section, n.passageText AS text
ORDER BY chunkId
