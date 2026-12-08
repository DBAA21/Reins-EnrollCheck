// DR-16: one batch of a deleted organization's packet nodes, applicants and documents (TI-04: all carry its orgId).
MATCH (n)
WHERE (n:Packet OR n:Applicant OR n:Document) AND n.orgId = $orgId
WITH n LIMIT $limit
DETACH DELETE n
RETURN count(*) AS deleted
