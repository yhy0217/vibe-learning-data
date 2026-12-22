package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.layout.inventory.LayoutProductOptionAvailableInventoryFetcher
import com.faire.prepack.PrePackUtils
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class LayoutPrepackOptionAvailableInventoryProducer @Inject constructor(
    private val productOptionAvailableInventoryFetcher: LayoutProductOptionAvailableInventoryFetcher,
) : Producer {
    @Produces
    fun produces(
        prepackData: List<PrePackUtils.DataLoader.PrepackData>,
    ): Map<Token<TokenType.PRODUCT_OPTION>, InventoryInformation> {
        val productTokens = prepackData.mapToSet { it.itemProductToken }
        return productOptionAvailableInventoryFetcher.getProductOptionInventoryInfo(productTokens)
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class ForPrePack
}
