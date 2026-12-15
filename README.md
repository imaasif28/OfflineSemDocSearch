# Offline Sem Doc Search

An Android application for **offline, meaning-based document search** built with **Room**, **AndroidX AppSearch**, and **LiteRT**. Queries run completely on-device with zero network dependency and sub-100 ms retrieval latency.

## Key Features

- **100% Offline Semantic Search**: Embeds documents and queries on-device without cloud APIs or network access.
- **Sub-100 ms Retrieval**: Hydrates L2-normalized chunk vectors from Room into a lock-free in-memory `VectorIndexCache` so cosine similarity (dot product) executes in milliseconds without SQLite disk I/O during search.
- **Hybrid Ranking**: Combines dense vector similarity (`0.78` weight) with AndroidX AppSearch prefix/relevance matching and snippet extraction (`0.22` weight).
- **LiteRT + Graceful Fallback**: Memory-maps `app/src/main/assets/embedding_model.tflite` zero-copy via LiteRT (`com.google.ai.edge.litert:litert`). When no `.tflite` asset is bundled, it automatically uses `FallbackSemanticEmbedder` (128-d L2-normalized feature-hashing with character 3-grams and concept-cluster expansion).
- **Interactive Demo UI**: Pre-seeds an offline sample corpus on first launch, displays live search latency and chunk telemetry, and lets you index new custom documents via the floating action button.

## Architecture

```text
User Query
   │
   ├──► LiteRtEmbeddingEngine (or FallbackSemanticEmbedder)
   │         └──► VectorIndexCache (in-memory L2-normalized chunks hydrated from Room)
   │
   └──► LocalAppSearchManager (AndroidX AppSearch local storage + snippets)
             │
             ▼
   SemanticSearchRepository (hybrid score fusion) ──► RecyclerView UI
```

### Key Modules

- **Embeddings (`app/src/main/java/com/aasif/offlinesemdocsearch/embedding/`)**
  - `EmbeddingEngine.kt` – Contract for on-device embedding generators.
  - `LiteRtEmbeddingEngine.kt` – Zero-copy `FileChannel.map` LiteRT `Interpreter` inference (`STRING` or `INT32` input tensors).
  - `FallbackSemanticEmbedder.kt` – Sub-millisecond deterministic semantic feature-hashing embedder.
  - `TextChunker.kt` – Sentence-aware overlapping chunker (`maxChars = 360`, `overlapChars = 60`).
  - `VectorMath.kt` – L2 normalization, dot product, and cosine similarity.
- **Room Persistence (`app/src/main/java/com/aasif/offlinesemdocsearch/data/local/`)**
  - `DocumentEntity.kt` & `DocumentChunkEntity.kt` – Document metadata and chunk embeddings (foreign key with `CASCADE` delete).
  - `EmbeddingConverters.kt` – Little-endian `FloatArray` ↔ `ByteArray` `TypeConverter`.
  - `DocumentDao.kt` & `SemanticDatabase.kt` – Room DAO and database singleton.
- **AndroidX AppSearch (`app/src/main/java/com/aasif/offlinesemdocsearch/data/appsearch/`)**
  - `AppSearchDocument.kt` – `@Document` schema with prefix-indexed `title`, `content`, and `tags`.
  - `LocalAppSearchManager.kt` – `LocalStorage` `AppSearchSession` wrapper for indexing, prefix search, and snippet extraction.
- **Repository & UI (`data/repository/`, `ui/`)**
  - `VectorIndexCache.kt` – Snapshot-based in-memory vector index.
  - `SemanticSearchRepository.kt` – Coordinates Room, AppSearch, LiteRT, and hybrid ranking.
  - `SearchViewModel.kt`, `SearchResultAdapter.kt`, `FirstFragment.kt`, `MainActivity.kt` – Live search UI and document indexing dialog.

## Tech Stack

- **Language**: Kotlin (`2.2.10`), Coroutines (`1.10.1`)
- **Android**: `minSdk 28`, `compileSdk 37`, `targetSdk 37`, AGP `9.4.1`, ViewBinding
- **Persistence**: Room `2.7.1` (KSP `2.2.10-2.0.2`)
- **Full-Text Search**: AndroidX AppSearch `1.1.0` (`appsearch`, `appsearch-local-storage`, `appsearch-compiler`)
- **On-Device ML**: LiteRT `1.2.0` (`com.google.ai.edge.litert:litert`)

## Using a Custom `.tflite` Embedding Model

1. Place your `.tflite` text-embedding model at `app/src/main/assets/embedding_model.tflite`.
2. Supported input tensor types are `STRING` (shape `[1]`) and `INT32` (shape `[1, seqLen]`), with a `FLOAT32` output embedding tensor of shape `[1, dim]`.
3. If the asset is omitted, `LiteRtEmbeddingEngine` automatically falls back to `FallbackSemanticEmbedder`.

## Build & Test

Run unit tests and build the debug APK:

```bash
./gradlew testDebugUnitTest assembleDebug
```
