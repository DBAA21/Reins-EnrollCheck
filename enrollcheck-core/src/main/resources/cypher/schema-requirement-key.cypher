CREATE CONSTRAINT requirement_key IF NOT EXISTS
FOR (r:Requirement) REQUIRE r.key IS UNIQUE
