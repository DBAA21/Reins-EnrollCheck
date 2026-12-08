// DR-16: how many nodes still carry the organization's id, whatever their label.
MATCH (n {orgId: $orgId})
RETURN count(n) AS nodes
