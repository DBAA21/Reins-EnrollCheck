UNWIND $citations AS cite
MATCH (r:Requirement {key: $pluginId + '|' + cite.requirementId})
MATCH (c:RegulationChunk {pluginId: $pluginId, passageId: cite.passageId})
MERGE (r)-[e:CITES]->(c)
SET e.order = cite.order
