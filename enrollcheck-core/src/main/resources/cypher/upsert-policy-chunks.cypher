// One organization's policy chunks (KL-01). A separate label from the shared regulations (KR-05), keyed by
// organization, so two organizations never share a node.
UNWIND $chunks AS c
MERGE (n:PolicyChunk {key: $orgId + '|' + c.chunkId})
SET n.orgId = $orgId, n.pluginId = $pluginId, n.documentId = $documentId, n.chunkId = c.chunkId,
    n.passageId = c.passageId, n.section = c.section, n.source = c.source, n.text = c.text,
    n.passageText = c.passageText, n.seq = c.seq, n.embeddingModel = $embeddingModel
WITH n, c
CALL db.create.setNodeVectorProperty(n, 'embedding', c.embedding)
