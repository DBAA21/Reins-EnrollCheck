MATCH (c:PolicyChunk {orgId: $orgId, documentId: $documentId})
WHERE NOT c.chunkId IN $chunkIds
DETACH DELETE c
