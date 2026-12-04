// TI-04: only this organization's packet.
MATCH (p:Packet {key: $orgId + '|' + $pluginId + '|' + $packetId})-[:SUBJECT_TO]->(r:Requirement)
WHERE p.orgId = $orgId
OPTIONAL MATCH (r)-[e:CHECKED_BY]->(x:Rule)
WITH r, e, x ORDER BY e.order
WITH r, collect(x.ruleId) AS rules
RETURN r.id AS requirement, r.description AS description, r.documentType AS documentType, r.checks AS checks,
       rules
ORDER BY requirement
