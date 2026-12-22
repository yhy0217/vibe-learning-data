package com.faire.badges.producers

import com.faire.badges.BadgesService
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.map
import kotlin.to

@Singleton
internal class ProductsByRenderingConfigProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    ): Map<LegacyRenderingConfig, List<BadgesService.Product>> {
        val badgesServiceProducts = products.values.map { product ->
            BadgesService.Product(
                token = product.token,
                brandToken = product.brandToken,
                firstPurchasableAt = product.firstPurchasableAt,
                isShowroomBrandApparelProduct = null,
                isNewBrand = BadgesService.Product.BrandAge.UNKNOWN,
                taxonomyTypeToken = product.taxonomyTypeToken,
            )
        }

        return mapOf(LegacyRenderingConfig.EVALUATE to badgesServiceProducts)
    }
}
