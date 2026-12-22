package com.faire.brand.header

import com.faire.brand.promos.toAnalyticsIdentifier
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PromoDisplayText.CtaNavigationAction
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction
import com.faire.proto.data.PromoDisplayText.PromoType
import com.faire.proto.samples.BrandSampleProgram
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderSamplesTagProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(brandSampleProgram: BrandSampleProgram?): HeaderTag? {
        if (brandSampleProgram?.isSamplesEnabledForSession != true) return null

        return HeaderTag(
            label = stringTranslator.get("brand_view.header.tag.samples"),
            ctaNavigationAction = CtaNavigationAction(
                deferredToClientAction = DeferredToClientAction(
                    samplesMetaData = DeferredToClientAction.SampleRequestFlowMetaData(),
                ),
            ),
            analyticsIdentifier = PromoType.SAMPLES.toAnalyticsIdentifier(),
        )
    }
}
