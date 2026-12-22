package com.faire.brand.header

import com.faire.brand.BrandAttributeHelpers
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderNewTagProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val clock: Clock,
) : Producer {
    @Produces
    fun produce(brand: Brand): HeaderTag? {
        val isNew = brand.isNew ?: BrandAttributeHelpers.isNewBrand(clock.currentDateTime(), brand.firstActiveAt)
        if (!isNew) return null

        return HeaderTag(
            label = stringTranslator.get("brand_view.header.tag.new"),
            analyticsIdentifier = NEW_TAG_ANALYTICS_IDENTIFIER,
        )
    }
}

private const val NEW_TAG_ANALYTICS_IDENTIFIER = "newBrand"
