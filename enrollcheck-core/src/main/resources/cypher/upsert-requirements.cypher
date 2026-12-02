// requires: the document types a presence check asks for (several for anyOf); empty if none.
// REQUIRES, CHECKED_BY and CITES edges carry an order, so queries return lists in declaration order.
MATCH (p:Plugin {id: $pluginId})
UNWIND $requirements AS req
MERGE (r:Requirement {key: $pluginId + '|' + req.id})
SET r.pluginId = $pluginId, r.id = req.id, r.description = req.description,
    r.documentType = req.documentType, r.checks = req.checks
MERGE (p)-[:DEFINES]->(r)
WITH r, req
OPTIONAL MATCH (r)-[old:REQUIRES|CHECKED_BY|CITES]->()
DELETE old
WITH DISTINCT r, req
UNWIND range(0, size(req.requires) - 1) AS i
MATCH (t:DocumentType {key: $pluginId + '|' + req.requires[i]})
MERGE (r)-[e:REQUIRES]->(t)
SET e.order = i
