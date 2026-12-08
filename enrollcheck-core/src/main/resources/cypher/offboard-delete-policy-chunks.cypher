// DR-16: one batch of a deleted organization's policy chunks (orphans too: any chunk with its orgId).
MATCH (c:PolicyChunk {orgId: $orgId})
WITH c LIMIT $limit
DETACH DELETE c
RETURN count(*) AS deleted
