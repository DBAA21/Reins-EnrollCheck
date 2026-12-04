// SPEC section 6: which documents are still missing, and under which rule.
// TI-04: only this organization's packet.
MATCH (p:Packet {key: $orgId + '|' + $pluginId + '|' + $packetId})-[:SUBJECT_TO]->(r:Requirement)
WHERE p.orgId = $orgId AND EXISTS { (r)-[:REQUIRES]->(:DocumentType) }
  AND NOT EXISTS { (r)-[:REQUIRES]->(:DocumentType)<-[:OF_TYPE]-(:Document)<-[:CONTAINS]-(p) }
OPTIONAL MATCH (r)-[e:REQUIRES]->(t:DocumentType)
WITH r, e, t ORDER BY e.order
WITH r, collect(t.label) AS documentTypes
OPTIONAL MATCH (r)-[ce:CITES]->(c:RegulationChunk)
WITH r, documentTypes, c.passageId AS passageId, min(ce.order) AS o, head(collect(c.section)) AS section
ORDER BY o
RETURN r.id AS requirement, documentTypes, collect(section) AS citations
ORDER BY requirement
