// KL-03: exact cosine over one organization's policy chunks of one plugin, limited to the session's snapshot.
// orgId, pluginId and the allowed passage ids filter before ORDER BY and LIMIT. Chunks of one passage collapse into
// the passage with its best score. The score is normalized like the vector index's cosine score, so the two rank
// together.
MATCH (c:PolicyChunk {orgId: $orgId, pluginId: $pluginId})
WHERE c.passageId IN $allowed
WITH c, vector.similarity.cosine(c.embedding, $embedding) AS score
WITH c.passageId AS chunkId, max(score) AS best, head(collect(c)) AS n
RETURN chunkId, n.section AS section, n.passageText AS text, n.source AS source, best AS score
ORDER BY score DESC, chunkId
LIMIT $k
