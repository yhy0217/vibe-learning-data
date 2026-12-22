package com.faire.brand.header

import com.faire.brand.shared.producer_qualifiers.IsShowroomBrand
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.category.CategoryNames
import com.faire.common.UrlFactory
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderShowroomTagProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) : Producer {
    @Produces
    fun produce(sessionData: SessionData, @IsShowroomBrand isShowroomBrand: Boolean): HeaderTag? {
        if (sessionData.retailerToken == null) return null
        if (!isShowroomBrand) return null

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        return HeaderTag(
            label = stringTranslator.get("brand_view.header.tag.showroom"),
            icon = FaireIcon(type = FaireIcon.Type.SHOWROOM_MANNEQUIN),
            ctaNavigationAction = PromoDisplayText.CtaNavigationAction(
                openLinkAction = PromoDisplayText.OpenLinkAction(ctaLink = urlFactory.categoryPage(CategoryNames.SHOWROOM).toString()),
            ),
            analyticsIdentifier = SHOWROOM_TAG_ANALYTICS_IDENTIFIER,
        )
    }
}

private const val SHOWROOM_TAG_ANALYTICS_IDENTIFIER = "showroom"
