package com.faire.layout.recommendations.sdui

import java.time.Duration

object ThematicIdeaConstants {
    const val IMAGES_PER_TILE = 3
    const val IMAGE_CANDIDATES_PER_TILE = 5
    const val MAX_IDEAS_PER_CAROUSEL = 12
    const val MAX_IMAGE_CANDIDATES_PER_CAROUSEL = MAX_IDEAS_PER_CAROUSEL * IMAGE_CANDIDATES_PER_TILE
    const val IDEAS_MARKED_SHOWN_PER_VIEW = 3
    val MAX_DISPLAY_DURATION: Duration = Duration.ofHours(24)
}
