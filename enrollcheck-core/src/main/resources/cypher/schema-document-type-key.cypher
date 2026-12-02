CREATE CONSTRAINT document_type_key IF NOT EXISTS
FOR (t:DocumentType) REQUIRE t.key IS UNIQUE
