MATCH (r:Requirement {key: $pluginId + '|' + $requirementId})-[:CITES]->(c:RegulationChunk)
WITH c.passageId AS chunkId, head(collect(c)) AS n
RETURN chunkId, n.section AS section, n.passageText AS text
ORDER BY chunkId
