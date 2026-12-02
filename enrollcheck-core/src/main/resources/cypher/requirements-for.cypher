MATCH (p:Packet {key: $pluginId + '|' + $packetId})-[:SUBJECT_TO]->(r:Requirement)
OPTIONAL MATCH (r)-[e:CHECKED_BY]->(x:Rule)
WITH r, e, x ORDER BY e.order
WITH r, collect(x.ruleId) AS rules
RETURN r.id AS requirement, r.description AS description, r.documentType AS documentType, r.checks AS checks,
       rules
ORDER BY requirement
