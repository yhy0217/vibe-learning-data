package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.layout.LayoutBrand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantActiveBrandsProducerTest {
    private val activeBrand = brand(active = true, isInternal = false)
    private val activeBrandWithoutInternalFlag = brand(active = true, isInternal = null)

    @Test
    fun `keeps active brands that are not internal, keyed by token`() {
        val brands = listOf(
            activeBrand,
            brand(active = false, isInternal = false),
            brand(active = null, isInternal = false),
            brand(active = true, isInternal = true),
            activeBrandWithoutInternalFlag,
        )

        val activeBrandsByToken = RetailerAssistantActiveBrandsProducer().produces(brands)

        assertThat(activeBrandsByToken).containsExactlyEntriesOf(
            linkedMapOf(
                activeBrand.token!!.toToken<BRAND>() to activeBrand,
                activeBrandWithoutInternalFlag.token!!.toToken<BRAND>() to activeBrandWithoutInternalFlag,
            ),
        )
    }

    @Test
    fun `keys the returned brands by token`() {
        assertThat(RetailerAssistantBrandsByTokenProducer().produces(listOf(activeBrand))).isEqualTo(
            mapOf(activeBrand.token!!.toToken<BRAND>() to activeBrand),
        )
    }

    private fun brand(active: Boolean?, isInternal: Boolean?): LayoutBrand {
        return LayoutBrand(token = Token.generate<BRAND>().id, active = active, isInternal = isInternal)
    }
}
