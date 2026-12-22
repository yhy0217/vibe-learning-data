package com.faire.shipping.rates.actions

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostUserType
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.rates.BuySwfRateRequest
import com.faire.shipments.rates.toRpcRequest
import com.faire.shipments.service.ShippingServiceException
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.proto.BuySwfRateRpcResponse
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class BuySwfRateRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: BuySwfRateRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var upsDapCarrierAccountService: UpsDapCarrierAccountService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<BRAND>
    private lateinit var originAddressToken: Token<ADDRESS>
    private lateinit var destinationAddressToken: Token<ADDRESS>

    @BeforeEach
    fun setUp() {
        originAddressToken = shippingAddressSeeder.create(
            name = "From Address",
            city = "San Francisco",
            state = LegacyStateOrProvince.CA,
            postalCode = "94102",
            country = Country.USA,
        )
        destinationAddressToken = shippingAddressSeeder.create(
            name = "To Address",
            city = "San Francisco",
            state = LegacyStateOrProvince.CA,
            postalCode = "94102",
            country = Country.USA,
        )
        brandToken = shippingBrandSeeder.create()
    }

    @Test
    fun `resolves user type from the origin and destination address tokens for UPS DAP`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        // userType is unset, so the service resolves it by running the UPS DAP carrier check
        // against the addresses looked up from the request's address tokens. With no carrier
        // account for the origin address, the terms validation rejects the purchase.
        assertThatThrownBy {
            buySwfRate(userType = EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN)
        }.isBadRequest("UPS carrier account not found for brand and address")
    }

    @Test
    fun `resolves child user type when UPS DAP terms are accepted`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = originAddressToken,
            brandEmailAddress = "brand@example.com",
            userFullName = "Test User",
        )
        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = originAddressToken,
        )

        // The UPS DAP check now succeeds and resolution yields CHILD_USER, so the flow proceeds
        // to the purchase and fails on the missing vendor order id instead of the terms check.
        assertThatThrownBy {
            buySwfRate(userType = EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN)
        }.isInstanceOf(ShippingServiceException::class.java)
            .satisfies { assertThat((it as ShippingServiceException).type).isEqualTo(ShippingServiceException.Type.ORDER_ID_NOT_FOUND) }
    }

    @Test
    fun `defaults to parent user without the UPS DAP check when the setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        // Resolution short-circuits to PARENT_USER without touching the UPS DAP carrier account,
        // so the flow reaches the purchase and fails on the missing vendor order id.
        assertThatThrownBy {
            buySwfRate(userType = EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN)
        }.isInstanceOf(ShippingServiceException::class.java)
            .satisfies { assertThat((it as ShippingServiceException).type).isEqualTo(ShippingServiceException.Type.ORDER_ID_NOT_FOUND) }
    }

    @Test
    fun `honors an explicitly provided user type and skips resolution`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        // A populated userType is honored as-is, so the UPS DAP terms check is never reached even
        // though the setting is enabled and no carrier account exists.
        assertThatThrownBy {
            buySwfRate(userType = EasyPostUserType.PARENT_USER)
        }.isInstanceOf(ShippingServiceException::class.java)
            .satisfies { assertThat((it as ShippingServiceException).type).isEqualTo(ShippingServiceException.Type.ORDER_ID_NOT_FOUND) }
    }

    private fun buySwfRate(userType: EasyPostUserType): BuySwfRateRpcResponse {
        val request = BuySwfRateRequest(
            buyData = BuyShippingRateData(
                apiVendor = ShippingApiVendor.EASYPOST,
                apiVendorOrderId = null,
                apiVendorParcelId = null,
                apiVendorRateId = null,
                serviceName = "Ground",
                carrierName = ShipmentCarrier.UPS_DAP.easyPostName,
                shippingAndHandlingCost = null,
                userType = userType,
            ),
            brandToken = brandToken,
            primaryBrandOrderToken = Token.generate<BRAND_ORDER>(),
            brandCurrency = USD,
            retailerCurrency = USD,
            currencyConversionDateTime = null,
            isFreeShipping = false,
            conversionRates = identityConversionRates(),
            originAddressToken = originAddressToken,
            destinationAddressToken = destinationAddressToken,
            isPickupRequested = false,
            isSignatureRequired = false,
            isEligibleForPackagingAndHandlingCost = false,
            shippingLabelPrintingPreference = null,
            shippingCostCapRetailerCurrency = moneyOf(100_00L, USD),
        ).toRpcRequest()
        // Drive the action inside a real action scope (as a request would) so its
        // MigratingEntityRouter.route(...) call can resolve the action-scoped database selector.
        return actionScopedRequestInformationProvider.enteringActionScope {
            action.BuySwfRate(request)
        }
    }

    private fun identityConversionRates(): BrandOrderConversionRates {
        val identityRate = CurrencyConversionRate(
            fromCurrency = USD.code,
            toCurrency = USD.code,
            rate = 1.0,
        )
        return BrandOrderConversionRates(
            brandToUsd = identityRate,
            brandToRetailer = identityRate,
        )
    }
}
