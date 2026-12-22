package com.faire.carts.v2

import com.faire.carts.CartSetting
import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FakeSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdatePathResolverTest {
    private val settings = FakeSettings.create(definitions = setOf(CartSetting))

    private val resolver = CartUpdatePathResolver(settings = settings)

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `uses the producer graph for a retailer in both treatments and records the graph assignment`() {
        settings.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, true)
        bucketIntoProducerGraphExperiment(isTreatment = true)

        assertThat(resolver.usesProducerGraph(retailerToken)).isTrue()
        settings.assertAssignments(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, retailerToken)
    }

    @Test
    fun `keeps a retailer in the producer graph control on the current path and records the graph assignment`() {
        settings.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, true)
        bucketIntoProducerGraphExperiment(isTreatment = false)

        assertThat(resolver.usesProducerGraph(retailerToken)).isFalse()
        settings.assertAssignments(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, retailerToken)
    }

    @Test
    fun `keeps a retailer outside the auto-resolution skip treatment on the current path without a graph assignment`() {
        settings.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, false)
        bucketIntoProducerGraphExperiment(isTreatment = true)

        assertThat(resolver.usesProducerGraph(retailerToken)).isFalse()
        settings.assertNoAssignments(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124)
    }

    private fun bucketIntoProducerGraphExperiment(isTreatment: Boolean) {
        settings.writeConfiguration(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = if (isTreatment) ONE_HUNDRED_PERCENT else ZERO_PERCENT
            }
        }
    }
}
