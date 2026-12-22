package com.faire.layout_compiler.product_tiles.rendering.qualifiers

import jakarta.inject.Qualifier

/** Each container's tiles that have a product token, truncated to the container's `maxTilesToShow`. */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class TruncatedProductTiles
