package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.TaxonomyTypeTokenResolver.resolveTaxonomyTypeToken
import com.faire.search.apparel.ShowroomProductChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Parity contract with the monolith producer of the same name, which delegates to
 * `ShowroomExperienceChecker.showShowroomExperienceOnPdp`. Despite the name, that gate is the *showroom*
 * experience check — a logged-in retailer, an apparel-category product, and a showroom brand — so this port
 * delegates to [ShowroomProductChecker] rather than to any mid-price-point check.
 *
 * The monolith short-circuits on a null retailer token before touching the checker; that ordering is kept so a
 * logged-out session never triggers the showroom lookups.
 *
 * [BaseProductProducer.BaseProductData] supplies the taxonomy type token [ShowroomProductChecker] needs: passing
 * null would make Layout's checker report false for every product whenever it resolves apparel by taxonomy type
 * rather than by the product cache. The token is resolved via [TaxonomyTypeTokenResolver] so a null on either of
 * `LayoutProduct`'s two taxonomy fields cannot produce that false negative on its own.
 */
@Singleton
internal class IsMidPricePointBrandApparelProductProducer @Inject constructor(
    private val showroomProductChecker: ShowroomProductChecker,
) : Producer {
    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        baseProductData: BaseProductProducer.BaseProductData,
        sessionData: SessionData,
    ): Boolean {
        if (sessionData.retailerToken == null) return false

        return showroomProductChecker.isShowroomProductBatched(
            productData = listOf(
                ShowroomProductChecker.ProductData(
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyTypeToken = baseProductData.product.resolveTaxonomyTypeToken(),
                ),
            ),
        ).getValue(productToken)
    }
}
