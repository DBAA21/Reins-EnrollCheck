UNWIND $types AS t
MERGE (d:DocumentType {key: $pluginId + '|' + t.id})
SET d.pluginId = $pluginId, d.id = t.id, d.label = t.label, d.fields = t.fields
