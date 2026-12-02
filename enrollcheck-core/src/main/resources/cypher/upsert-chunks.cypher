UNWIND $chunks AS c
MERGE (n:RegulationChunk {key: $pluginId + '|' + c.chunkId})
SET n.pluginId = $pluginId, n.chunkId = c.chunkId, n.passageId = c.passageId, n.section = c.section,
    n.text = c.text, n.passageText = c.passageText, n.seq = c.seq, n.embeddingModel = $embeddingModel
WITH n, c
CALL db.create.setNodeVectorProperty(n, 'embedding', c.embedding)
