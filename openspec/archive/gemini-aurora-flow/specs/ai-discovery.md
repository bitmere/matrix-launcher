# Spec — AI Discovery Aurora Flow

## Requirements
- AI Discovery loading stage renders a wide, borderless horizontal flowing aurora ribbon (`360dp × 116dp` for AI Discovery, `240dp × 78dp` for standard search) with zero circular rim or hard clipping border.
- Palette follows Google's 2025/2026 Gemini spark SVG stops (`#3186FF`, `#BD99FE`, `#FC413D`, `#FFE432`, `#00B95C`) mapped cleanly across the bright visible core with screen-like hue-preserving blending.
- Non-AI catalog search uses the calmer blue–periwinkle–lilac stops (`#3186FF`, `#4893FC`, `#749BFF`, `#969DFF`, `#BD99FE`).
- API 33+ uses a premultiplied-alpha AGSL `RuntimeShader` with `pow(max(..., 0.0001), ...)` NaN guards and explicit `half4` return cast; API 26–32 uses a hoisted-`Path` `BlendMode.Screen` Canvas fallback.
- Respects reduced motion (`LocalMatrixCapabilities.current.transitions`).
