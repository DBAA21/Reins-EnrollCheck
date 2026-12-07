// KL-02: a removed document is never searched again.
MATCH (c:PolicyChunk {orgId: $orgId, documentId: $documentId})
DETACH DELETE c
