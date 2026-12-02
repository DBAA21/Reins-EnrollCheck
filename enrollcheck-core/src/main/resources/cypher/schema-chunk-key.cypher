CREATE CONSTRAINT regulation_chunk_key IF NOT EXISTS
FOR (c:RegulationChunk) REQUIRE c.key IS UNIQUE
