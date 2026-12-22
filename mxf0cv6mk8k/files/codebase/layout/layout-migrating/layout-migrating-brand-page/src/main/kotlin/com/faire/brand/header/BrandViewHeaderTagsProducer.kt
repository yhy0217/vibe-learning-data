package com.faire.brand.header

import com.faire.brand.header.producer_qualifiers.DdpTag
import com.faire.brand.header.producer_qualifiers.ExclusivityTag
import com.faire.brand.header.producer_qualifiers.FaireSourceTag
import com.faire.brand.header.producer_qualifiers.GuaranteedFreeShippingTag
import com.faire.brand.header.producer_qualifiers.InsiderTag
import com.faire.brand.header.producer_qualifiers.NewTag
import com.faire.brand.header.producer_qualifiers.SamplesTag
import com.faire.brand.header.producer_qualifiers.ShowroomTag
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import com.faire.shipments.InsiderFreeShippingDedupResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderTagsProducer @Inject internal constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produce(
        @NewTag newTag: HeaderTag?,
        @InsiderTag insiderTag: HeaderTag?,
        @GuaranteedFreeShippingTag guaranteedFreeShippingTag: HeaderTag?,
        @DdpTag ddpTag: HeaderTag?,
        @FaireSourceTag faireSourceTag: HeaderTag?,
        @ExclusivityTag exclusivityTag: HeaderTag?,
        @SamplesTag samplesTag: HeaderTag?,
        @ShowroomTag showroomTag: HeaderTag?,
    ): List<HeaderTag> {
        val excludeGuaranteedFreeShipping = InsiderFreeShippingDedupResolver
            .excludeGuaranteedFreeShippingFromDedup(settings)
        val freeShippingTags = if (excludeGuaranteedFreeShipping) {
            listOfNotNull(insiderTag, guaranteedFreeShippingTag)
        } else {
            listOfNotNull(insiderTag ?: guaranteedFreeShippingTag)
        }
        return listOfNotNull(newTag, ddpTag) + freeShippingTags + listOfNotNull(
            faireSourceTag,
            exclusivityTag,
            samplesTag,
            showroomTag,
        )
    }
}
