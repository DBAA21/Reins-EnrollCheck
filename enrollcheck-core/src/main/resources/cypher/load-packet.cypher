// KR-06: the packet, its applicant and documents, and SUBJECT_TO edges. Reloading replaces them.
MERGE (p:Packet {key: $pluginId + '|' + $packetId})
SET p.pluginId = $pluginId, p.packetId = $packetId, p.asOfDate = $asOfDate
MERGE (a:Applicant {key: $pluginId + '|' + $packetId})
SET a.applicantId = $packetId, a.attributes = $attributesJson
MERGE (p)-[:FOR]->(a)
WITH p
OPTIONAL MATCH (p)-[:CONTAINS]->(old:Document)
DETACH DELETE old
WITH DISTINCT p
OPTIONAL MATCH (p)-[s:SUBJECT_TO]->()
DELETE s
WITH DISTINCT p
CALL (p) {
  UNWIND $documents AS doc
  CREATE (d:Document {key: p.key + '|' + doc.documentId, documentId: doc.documentId, pageCount: doc.pageCount})
  CREATE (p)-[:CONTAINS]->(d)
  WITH d, doc
  MATCH (t:DocumentType {key: $pluginId + '|' + doc.type})
  CREATE (d)-[:OF_TYPE]->(t)
}
CALL (p) {
  UNWIND $applicable AS requirementId
  MATCH (r:Requirement {key: $pluginId + '|' + requirementId})
  CREATE (p)-[:SUBJECT_TO]->(r)
}
