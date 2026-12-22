# Tasks — Siri AI Orb, Poster Fallbacks & Live Streaming

- [x] Replace orbiting-circle `MatrixLiquidSiriOrb` with API 33+ AGSL shader and upgraded API 26–32 silk-ribbon fallback.
- [x] Add SSE streaming transport (`MatrixAiTransport.kt`) and enable live streaming across OpenAI-compatible and Gemini workflows (`MatrixAiProviders.kt`).
- [x] Add MCP tool completion streaming (`MatrixAiTools.kt`) and live Liquid Glass activity ticker (`MatrixSearchOrb.kt`, `MatrixSearchScreen.kt`).
- [x] Fix missing-poster fallbacks, cross-type Cinemeta retry, Tier-5 matching, URL sanitization, and adaptive poster progress (`CinemetaClient.kt`, `MatrixSearchRepository.kt`).
- [x] Add JVM unit tests (`MatrixSearchOrbTest.kt`), bump `version.properties` to `3.2.2` (`213`), update `CHANGELOG.md` and `README.md`.
- [ ] Run structure checks, Python tests, Gradle JVM tests/build, open PR, wait for green CI, squash merge, and publish `v3.2.2`.
