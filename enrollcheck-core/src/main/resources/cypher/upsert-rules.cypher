UNWIND $rules AS rule
MATCH (r:Requirement {key: $pluginId + '|' + rule.requirementId})
MERGE (x:Rule {key: $pluginId + '|' + rule.ruleId})
SET x.pluginId = $pluginId, x.ruleId = rule.ruleId
MERGE (r)-[e:CHECKED_BY]->(x)
SET e.order = rule.order
