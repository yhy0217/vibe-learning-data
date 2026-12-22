// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.customization_fields

import com.faire.brand.homepage_banners.BrandHomepageNotification
import com.faire.common.SupportArticle
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.brand.homepage_banners.BrandHomepageBannerName.BRAND_CUSTOMIZATION_FIELDS_ANNOUNCEMENT_BANNER
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.INFORMATION
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class CustomizationFieldsAnnouncementBanner @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) : BrandHomepageNotification(
    notificationType = Type.UPDATE,
    notificationName = BRAND_CUSTOMIZATION_FIELDS_ANNOUNCEMENT_BANNER,
) {
    override fun getNotificationDataIfEligible(): NotificationData? {
        if (isDismissedOrExpired()) return null

        val hasLiveCustomizableProducts = transactor.callReplicaReadOnly { session ->
            CustomizationFieldsAnnouncementBannerQueries.existsActiveOnPublishedProductByBrandToken(
                session = session,
                brandToken = brandToken,
            )
        }
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val keyPrefix = if (hasLiveCustomizableProducts) {
            "brand_homepage_banners.brand_customization_fields_live_products_announcement_banner"
        } else {
            "brand_homepage_banners.brand_customization_fields_announcement_banner"
        }
        return NotificationData(
            title = stringTranslator.get("$keyPrefix.title"),
            bodyText = stringTranslator.get("$keyPrefix.description"),
            cta = stringTranslator.get("$keyPrefix.cta"),
            ctaUrl = if (hasLiveCustomizableProducts) {
                urlFactory.brandProducts(brandToken = brandToken).newBuilder()
                    .addEncodedQueryParameter("filters", "CUSTOMIZABLE:EQUAL_TO:TRUE")
                    .build()
                    .getRelative()
            } else {
                urlFactory.supportArticle(SupportArticle.CUSTOMIZABLE_PRODUCTS).getRelative()
            },
            isCtaTargetNewTab = !hasLiveCustomizableProducts,
            icon = FaireIcon(type = INFORMATION),
        )
    }
}
