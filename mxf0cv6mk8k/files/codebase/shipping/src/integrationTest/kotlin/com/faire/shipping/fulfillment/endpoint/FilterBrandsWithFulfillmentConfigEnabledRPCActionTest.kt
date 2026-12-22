package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcRequest
import com.faire.shipping.proto.FilterBrandsWithFulfillmentConfigEnabledRpcResponse
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FilterBrandsWithFulfillmentConfigEnabledRPCActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    lateinit var action: FilterBrandsWithFulfillmentConfigEnabledRPCAction

    @Inject
    lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    @CrdbDefaultCustom
    lateinit var transactor: Transactor

    @Test
    fun `returns only brands with config enabled`() {
        val enabledBrand = Token.generate<BRAND>()
        val disabledBrand = Token.generate<BRAND>()

        seedConfig(enabledBrand, FulfillmentConfigType.ORDER_SYNC, enabled = true)
        seedConfig(disabledBrand, FulfillmentConfigType.ORDER_SYNC, enabled = false)

        val response = filterInScope(
            FilterBrandsWithFulfillmentConfigEnabledRpcRequest(
                brandTokens = listOf(enabledBrand.id, disabledBrand.id),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.ORDER_SYNC,
            ),
        )

        assertThat(response.enabledBrandTokens).containsExactly(enabledBrand.id)
    }

    @Test
    fun `fails when brand tokens list is empty`() {
        assertThatThrownBy {
            filterInScope(
                FilterBrandsWithFulfillmentConfigEnabledRpcRequest(
                    brandTokens = listOf(),
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    configType = FulfillmentConfigType.ORDER_SYNC,
                ),
            )
        }.isBadRequest("brandTokens must not be empty")
    }

    @Test
    fun `filters by config type - brand enabled for one type but not another`() {
        val brand = Token.generate<BRAND>()

        seedConfig(brand, FulfillmentConfigType.PRODUCT_SYNC, enabled = true)
        seedConfig(brand, FulfillmentConfigType.ORDER_SYNC, enabled = false)

        val productSyncResponse = filterInScope(
            FilterBrandsWithFulfillmentConfigEnabledRpcRequest(
                brandTokens = listOf(brand.id),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PRODUCT_SYNC,
            ),
        )
        assertThat(productSyncResponse.enabledBrandTokens).containsExactly(brand.id)

        val orderSyncResponse = filterInScope(
            FilterBrandsWithFulfillmentConfigEnabledRpcRequest(
                brandTokens = listOf(brand.id),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.ORDER_SYNC,
            ),
        )
        assertThat(orderSyncResponse.enabledBrandTokens).isEmpty()
    }

    @Test
    fun `fails when fulfillmentVendor is null`() {
        assertThatThrownBy {
            filterInScope(
                FilterBrandsWithFulfillmentConfigEnabledRpcRequest(
                    brandTokens = listOf(Token.generate<BRAND>().id),
                    fulfillmentVendor = null,
                    configType = FulfillmentConfigType.ORDER_SYNC,
                ),
            )
        }.isBadRequest("fulfillmentVendor must not be null")
    }

    @Test
    fun `fails when configType is null`() {
        assertThatThrownBy {
            filterInScope(
                FilterBrandsWithFulfillmentConfigEnabledRpcRequest(
                    brandTokens = listOf(Token.generate<BRAND>().id),
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    configType = null,
                ),
            )
        }.isBadRequest("configType must not be null")
    }

    private fun filterInScope(
        request: FilterBrandsWithFulfillmentConfigEnabledRpcRequest,
    ): FilterBrandsWithFulfillmentConfigEnabledRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.FilterBrandsWithFulfillmentConfigEnabled(request)
        }

    private fun seedConfig(
        brandToken: Token<BRAND>,
        configType: FulfillmentConfigType,
        enabled: Boolean,
    ) {
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = configType,
                enabled = enabled,
            )
        }
    }
}
