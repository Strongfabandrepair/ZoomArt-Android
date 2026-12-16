package com.example.zoomart.model

/**
 * Active eraser behavior mode:
 *  - [MASK]: Layer-scoped DST_OUT masking strokes (default). Cuts cleanly at pixel/brush
 *    granularity inside the active layer only, preserves neighboring geometry, and supports overpainting.
 *  - [SLICE]: Geometric circle-to-segment vector eraser splitting strokes at exact boundaries.
 */
enum class EraserMode {
    MASK,
    SLICE,
}
