MATCH (:RegulationChunk {pluginId: $pluginId})-[old:NEXT]->()
DELETE old
WITH count(*) AS removed
UNWIND $pairs AS pair
MATCH (a:RegulationChunk {key: $pluginId + '|' + pair.from})
MATCH (b:RegulationChunk {key: $pluginId + '|' + pair.to})
MERGE (a)-[:NEXT]->(b)
