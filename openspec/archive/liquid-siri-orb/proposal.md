# Matrix 3.2.1 — Centered Liquid Glass Siri Orb for AI Discovery

## Summary
Replaces the boxy developer-style MCP status card in Search / AI Discovery with a centered Liquid Glass v2 Siri-inspired iridescent orb stage, calm human-friendly progress labels, and a minimal 4-dot stage indicator.

## Motivation
User feedback after testing `v3.2.0` on TCL G08: the top-aligned MCP status box and `"▶"`/`"✓"` technical log felt out of place next to the refined Liquid Glass v2 aesthetic. A centered floating glass orb matches the modern Apple Liquid Glass / Siri visual language while staying lightweight (single `Canvas` pass, zero `saveLayer`/`clipPath`, zero per-frame allocations) on `STATIC` TVs.
