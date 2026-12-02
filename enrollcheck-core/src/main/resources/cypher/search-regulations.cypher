// Vector search filtered to one plugin (KR-03). $candidates > $k leaves room for other plugins' hits;
// chunks of one passage collapse into the passage with its best score.
CALL db.index.vector.queryNodes('regulation_chunk_embedding', $candidates, $embedding) YIELD node, score
WHERE node.pluginId = $pluginId
WITH node.passageId AS chunkId, max(score) AS best, head(collect(node)) AS n
RETURN chunkId, n.section AS section, n.passageText AS text, best AS score
ORDER BY score DESC, chunkId
LIMIT $k
