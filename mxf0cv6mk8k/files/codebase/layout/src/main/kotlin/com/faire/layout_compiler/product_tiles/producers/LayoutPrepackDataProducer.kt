package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.prepack.LayoutPrePackUtilsDataLoader
import com.faire.prepack.PrePackUtils
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPrepackDataProducer @Inject constructor(
    private val layoutPrePackUtilsDataLoader: LayoutPrePackUtilsDataLoader,
) : Producer {
    @Produces
    fun produce(
        productTokens: Set<Token<PRODUCT>>,
    ): List<PrePackUtils.DataLoader.PrepackData> {
        return layoutPrePackUtilsDataLoader.getPrepackDataByProductTokens(productTokens)
    }
}
