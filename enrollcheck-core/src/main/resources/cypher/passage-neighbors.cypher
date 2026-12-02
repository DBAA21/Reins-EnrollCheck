// KR-04 sentence window: the passages just before and after one passage, by NEXT edges.
MATCH (c:RegulationChunk {pluginId: $pluginId, passageId: $chunkId})
OPTIONAL MATCH (prev:RegulationChunk)-[:NEXT]->(c) WHERE prev.passageId <> $chunkId
OPTIONAL MATCH (c)-[:NEXT]->(next:RegulationChunk) WHERE next.passageId <> $chunkId
WITH collect(DISTINCT prev) AS before, collect(DISTINCT next) AS after
UNWIND before + after AS n
RETURN DISTINCT n.passageId AS chunkId, n.section AS section, n.passageText AS text, n.seq AS seq
ORDER BY seq
