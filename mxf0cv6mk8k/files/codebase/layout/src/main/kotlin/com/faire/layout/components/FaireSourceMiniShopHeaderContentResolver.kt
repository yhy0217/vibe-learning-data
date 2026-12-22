package com.faire.layout.components

import com.faire.layout.components.FaireSourceMiniShopSource.BRAND_PAGE
import com.faire.layout.components.FaireSourceMiniShopSource.PRODUCT_PAGE
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.OpenModalAction.OpenFaireSourceInfoModal

internal enum class FaireSourceMiniShopSource(val value: String) {
    PRODUCT_PAGE("product_page"),
    BRAND_PAGE("brand_page"),
}

internal data class FaireSourceMiniShopHeaderContent(
    val title: String,
    val subtitle: String,
    val subtitleCta: String,
    val suffixCtaAction: Action,
)

internal object FaireSourceMiniShopHeaderContentResolver {
    private const val BRAND_NAME_CHARACTER_LIMIT = 25

    fun resolveHeaderContent(
        source: FaireSourceMiniShopSource,
        brandName: String,
        isMobileApp: Boolean,
        stringTranslator: StringTranslator,
        formattedOrderMinimum: String,
        subtitleCtaUrl: String,
    ): FaireSourceMiniShopHeaderContent {
        return when (source) {
            PRODUCT_PAGE -> resolveProductPageContent(
                brandName = brandName,
                isMobileApp = isMobileApp,
                stringTranslator = stringTranslator,
                subtitleCtaUrl = subtitleCtaUrl,
            )
            BRAND_PAGE -> resolveBrandPageContent(
                brandName = brandName,
                stringTranslator = stringTranslator,
                formattedOrderMinimum = formattedOrderMinimum,
                subtitleCtaUrl = subtitleCtaUrl,
            )
        }
    }

    private fun resolveBrandPageContent(
        brandName: String,
        stringTranslator: StringTranslator,
        formattedOrderMinimum: String,
        subtitleCtaUrl: String,
    ): FaireSourceMiniShopHeaderContent {
        val title = if (brandName.length > BRAND_NAME_CHARACTER_LIMIT) {
            stringTranslator.get(
                "layout.product.faire_source_mini_shop.brand_page.bundle.default_title",
                mapOf("orderMinimum" to formattedOrderMinimum),
            )
        } else {
            stringTranslator.get(
                "layout.product.faire_source_mini_shop.brand_page.bundle.title",
                mapOf(
                    "brand" to brandName,
                    "orderMinimum" to formattedOrderMinimum,
                ),
            )
        }
        return FaireSourceMiniShopHeaderContent(
            title = title,
            subtitle = stringTranslator.get("layout.product.faire_source_mini_shop.updated.description"),
            subtitleCta = stringTranslator.get("layout.product.faire_source_mini_shop.updated.subtitle_cta"),
            suffixCtaAction = Action(
                navigate = NavigateAction(
                    newTabLink = subtitleCtaUrl,
                ),
            ),
        )
    }

    private fun resolveProductPageContent(
        brandName: String,
        isMobileApp: Boolean,
        stringTranslator: StringTranslator,
        subtitleCtaUrl: String,
    ): FaireSourceMiniShopHeaderContent {
        val useDefaultCopy = brandName.length > BRAND_NAME_CHARACTER_LIMIT
        return FaireSourceMiniShopHeaderContent(
            title = if (useDefaultCopy) {
                stringTranslator.get("layout.product.faire_source_mini_shop.default_title")
            } else {
                stringTranslator.get("layout.product.faire_source_mini_shop.title", brandName)
            },
            subtitle = if (useDefaultCopy) {
                stringTranslator.get("layout.product.faire_source_mini_shop.default_description")
            } else {
                stringTranslator.get("layout.product.faire_source_mini_shop.description", brandName)
            },
            subtitleCta = stringTranslator.get("layout.faire_source.mini_shop.header.subtitle_cta"),
            suffixCtaAction = if (isMobileApp) {
                Action(
                    navigate = NavigateAction(
                        link = subtitleCtaUrl,
                    ),
                )
            } else {
                Action(
                    openModal = OpenModalAction(
                        openFaireSourceInfoModal = OpenFaireSourceInfoModal(),
                    ),
                )
            },
        )
    }
}
