// DR-16: the catch-all. Any other node tagged with the deleted organization's id, whatever its label. The shared
// regulations and plugin nodes carry no orgId, so they never match.
MATCH (n {orgId: $orgId})
WITH n LIMIT $limit
DETACH DELETE n
RETURN count(*) AS deleted
