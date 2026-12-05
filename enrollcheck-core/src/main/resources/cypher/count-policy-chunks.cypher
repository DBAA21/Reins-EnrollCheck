MATCH (c:PolicyChunk {orgId: $orgId, documentId: $documentId})
RETURN count(c) AS chunks, count(DISTINCT c.passageId) AS passages
