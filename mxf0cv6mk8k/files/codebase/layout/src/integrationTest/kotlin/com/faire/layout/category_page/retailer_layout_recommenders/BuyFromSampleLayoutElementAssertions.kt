package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.OnClickEventNames
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ObjectAssert

internal fun ObjectAssert<LayoutElement>.isBuyFromSamplesCarousel(
    size: Int = 4,
    expectedMainText: String = "Products you recently sampled",
    expectedDescriptionText: String? = null,
    containsBrandTokens: List<Token<BRAND>>,
    containsProductTokens: List<Token<PRODUCT>>,
    isApp: Boolean = false,
    retailerToken: String,
    useQuickAddProductTile: Boolean = false,
) {
    satisfies { layoutElement ->
        assertThat(layoutElement.ctaText).isNull()
        assertThat(layoutElement.ctaLink).isNull()
        assertThat(layoutElement.retailerIdentifier).isEqualTo(retailerToken)
        assertThat(layoutElement.layoutElementData).hasSize(size)
        assertThat(layoutElement.mainText).isEqualTo(expectedMainText)
        assertThat(layoutElement.descriptionText).isEqualTo(expectedDescriptionText)
        assertThat(layoutElement.displayPage).isEqualTo(LayoutElement.DisplayPage.CATEGORY_PAGE)
        assertThat(layoutElement.onClickEventName)
            .isEqualTo(OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL)

        if (isApp && useQuickAddProductTile) {
            assertThat(layoutElement.layoutElementData).allMatch { it.quickAddProductTile != null }
            assertThat(
                layoutElement.layoutElementData.map { layoutElementData ->
                    layoutElementData.quickAddProductTile!!.product!!.token!!.toToken<PRODUCT>()
                },
            ).containsExactlyInAnyOrderElementsOf(containsProductTokens)
        } else {
            assertThat(layoutElement.layoutElementData).allMatch { it.leanProductWithBrandTile != null }

            assertThat(
                layoutElement.layoutElementData.map { layoutElementData ->
                    layoutElementData.leanProductWithBrandTile!!.brand!!.token!!.toToken<BRAND>()
                }.distinct(),
            ).containsExactlyInAnyOrderElementsOf(containsBrandTokens)

            assertThat(
                layoutElement.layoutElementData.map { layoutElementData ->
                    layoutElementData.leanProductWithBrandTile!!.product!!.product!!.token!!.toToken<PRODUCT>()
                },
            ).containsExactlyInAnyOrderElementsOf(containsProductTokens)
        }
    }
}

internal fun ObjectAssert<Component>.isBuyFromSamplesCarouselSDUI(
    size: Int = 4,
    expectedMainText: String = "Products you recently sampled",
    expectedDescriptionText: String? = null,
    containsBrandTokens: List<Token<BRAND>>,
    containsProductTokens: List<Token<PRODUCT>>,
    isApp: Boolean = false,
) {
    satisfies { component ->
        assertThat(component.carouselComponent!!.ctaButton).isNull()
        assertThat(component.carouselComponent!!.tiles).hasSize(size)
        assertThat(component.carouselComponent!!.title!!.text).isEqualTo(expectedMainText)
        assertThat(component.carouselComponent!!.subTitle?.text).isEqualTo(expectedDescriptionText)
        assertThat(component.loggingData!!.componentName)
            .isEqualTo(OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL)

        if (isApp) {
            assertThat(component.carouselComponent!!.tiles).allMatch { it.productTile != null }
            assertThat(
                component.carouselComponent!!.tiles.map { layoutElementData ->
                    layoutElementData.productTile!!.product!!.product!!.token!!.toToken<PRODUCT>()
                },
            ).containsExactlyInAnyOrderElementsOf(containsProductTokens)
        } else {
            assertThat(component.carouselComponent!!.tiles).allMatch { it.productWithBrandInfoTile != null }

            assertThat(
                component.carouselComponent!!.tiles.map { layoutElementData ->
                    layoutElementData.productWithBrandInfoTile!!.brand!!.token!!.toToken<BRAND>()
                }.distinct(),
            ).containsExactlyInAnyOrderElementsOf(containsBrandTokens)

            assertThat(
                component.carouselComponent!!.tiles.map { layoutElementData ->
                    layoutElementData.productWithBrandInfoTile!!.product!!.product!!.token!!.toToken<PRODUCT>()
                },
            ).containsExactlyInAnyOrderElementsOf(containsProductTokens)
        }
    }
}
