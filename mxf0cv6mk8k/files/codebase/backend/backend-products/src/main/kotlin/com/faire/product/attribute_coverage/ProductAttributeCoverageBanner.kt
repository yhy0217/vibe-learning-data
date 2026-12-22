// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.attribute_coverage

import com.faire.brand.homepage_banners.BrandHomepageNotification
import com.faire.common.UrlFactory
import com.faire.localization.StringTranslator
import com.faire.proto.brand.homepage_banners.BrandHomepageBannerName
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Sizing
import com.faire.proto.product.ProductAttributeCoveragePhase

internal abstract class ProductAttributeCoverageBanner(
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val productAttributeCoverageService: ProductAttributeCoverageService,
    private val targetPhase: ProductAttributeCoveragePhase,
    private val translationKeySuffix: String,
    notificationName: BrandHomepageBannerName,
) : BrandHomepageNotification(
    notificationType = Type.UPDATE,
    notificationName = notificationName,
) {
    override fun getNotificationDataIfEligible(): NotificationData? {
        if (isDismissed()) {
            return null
        }

        val phase = productAttributeCoverageService.getPhase(brandToken)
        if (phase != targetPhase) {
            return null
        }

        val brandProductsPageCtaUrl = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = false)
            .brandProducts()
            .toString()
        val bannerIcon = FaireIcon(type = FaireIcon.Type.ANNOUNCEMENT, iconSize = Sizing.SIZING_L)

        return NotificationData(
            title = stringTranslator.get("brand_homepage_banners.$translationKeySuffix.title"),
            bodyText = stringTranslator.get("brand_homepage_banners.$translationKeySuffix.body_text"),
            cta = stringTranslator.get("brand_homepage_banners.$translationKeySuffix.cta"),
            ctaUrl = brandProductsPageCtaUrl,
            isCtaTargetNewTab = false,
            icon = bannerIcon,
        )
    }
}
