package com.faire.brand.banner.produer_qualifiers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Qualifier
import kotlin.annotation.AnnotationRetention.RUNTIME

@Qualifier
@Retention(RUNTIME)
@TagProductArea(ProductArea.FAIRE_SOURCE)
annotation class FaireSource
