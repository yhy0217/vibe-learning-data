package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.pdp.PdpSetting.PDP_VARIANT_ON_PDP_UPSELLS_261020
import com.faire.pdp.producers.suggested_orders.RetailerCartQuantities
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.faire.proto.data.Retailer
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerCartQuantitiesProducerPersistenceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerCartQuantitiesProducer: RetailerCartQuantitiesProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val cartToken = Token.generate<CART>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `cart quantities are emitted per option of the product in the retailer's active cart in PDP_VARIANT_ON_PDP_UPSELLS_261020 treatment`() {
        settingsMutator.writeSingleValue(PDP_VARIANT_ON_PDP_UPSELLS_261020, true)
        seedCartItem(quantity = 2L)
        seedCartItem(quantity = 1L)

        assertThat(produce()!!.quantityByProductOptionToken).containsOnly(entry(optionToken, 3L))
    }

    @Test
    fun `no cart quantities in PDP_VARIANT_ON_PDP_UPSELLS_261020 control`() {
        settingsMutator.writeSingleValue(PDP_VARIANT_ON_PDP_UPSELLS_261020, false)
        seedCartItem(quantity = 2L)

        assertThat(produce()).isNull()
    }

    private fun produce(): RetailerCartQuantities? = retailerCartQuantitiesProducer.produces(
        sessionData = FakeRetailerSessionData(retailerToken = Token.generate()),
        productToken = productToken,
        retailer = Retailer(activeCartToken = cartToken.id),
        productOrderHistory = null,
        variantUpsellRanking = Result.success(ranking()),
    )

    private fun seedCartItem(quantity: Long) {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = Token.generate<BRAND>(),
            retailerToken = Token.generate(),
            productToken = productToken,
            productOptionToken = optionToken,
            quantity = quantity,
        )
    }

    private fun ranking(): VariantUpsellRanking = VariantUpsellRanking(
        sizeCount = null,
        showAllSizes = false,
        styles = listOf(RankedStyle(score = 9L, options = listOf(RankedOption(token = optionToken, score = 9L)))),
    )
}
