// 384 dimensions: all-MiniLM-L6-v2 (MiniLmEmbedder.DIMENSION).
CREATE VECTOR INDEX regulation_chunk_embedding IF NOT EXISTS
FOR (c:RegulationChunk) ON c.embedding
OPTIONS { indexConfig: { `vector.dimensions`: 384, `vector.similarity_function`: 'cosine' } }
