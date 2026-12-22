package com.faire.shipments.insurance.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit.EUR
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_DISMISSED_GLOBAL_INSURANCE_OPT_IN_BANNER
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER
import com.faire.shipments.insurance.ShipmentInsuranceModule
import com.faire.shipments.shipping_profile.DbBrandShippingPreference
import com.faire.shipping.TestDb
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandMilestoneSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcRequest
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcResponse
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

/**
 * Runs on MySQL: brand_shipping_preferences and brand_milestones stay on MySQL (VALP-370). The rate path never touches
 * insurance entities, so the MySQL test module's custom transactor alias is enough to build the insurance wiring.
 */

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetShipmentInsuranceRateRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(TestShippingAppModule(db = TestDb.MYSQL), ShipmentInsuranceModule)

    @Inject
    private lateinit var shippingRPCServiceApisClient: GetShipmentInsuranceRateRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var shippingBrandMilestoneSeeder: ShippingBrandMilestoneSeeder

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var brandShippingPreferenceFactory: DbBrandShippingPreference.Factory

    @Test
    fun `GetShipmentInsuranceRate returns expected insurance by percentage`() {
        sessionDataProvider.set(BasicUser(), brandToken = Token.generate<TokenType.BRAND>())
        val response = getShipmentInsuranceRate(
            GetShipmentInsuranceRateRpcRequest(
                grossBrandTotal = moneyOf(120_00L, USD),
            ),
        )

        assertThat(response.shipmentInsuranceRate!!.insuranceCost).isEqualTo(moneyOf(1_20L, CurrencyUnit.USD))
    }

    @Test
    fun `GetShipmentInsuranceRate throws when no gross total is provided`() {
        sessionDataProvider.set(BasicUser(), brandToken = Token.generate<TokenType.BRAND>())

        assertThatThrownBy {
            getShipmentInsuranceRate(
                GetShipmentInsuranceRateRpcRequest(),
            )
        }.isBadRequest()
    }

    @Test
    fun `GetShipmentInsuranceRate returns expected insurance by minimum value`() {
        sessionDataProvider.set(BasicUser(), brandToken = Token.generate<TokenType.BRAND>())
        val response = getShipmentInsuranceRate(
            GetShipmentInsuranceRateRpcRequest(
                grossBrandTotal = moneyOf(20_00L, USD),
            ),
        )

        assertThat(response.shipmentInsuranceRate!!.insuranceCost).isEqualTo(moneyOf(1_00L, CurrencyUnit.USD))
    }

    @Test
    fun `GetShipmentInsuranceRate applies the minimum to each package value provided`() {
        sessionDataProvider.set(BasicUser(), brandToken = Token.generate<TokenType.BRAND>())
        val response = getShipmentInsuranceRate(
            GetShipmentInsuranceRateRpcRequest(
                grossBrandTotal = moneyOf(60_00L, USD),
                packageValueByVendorReference = mapOf(
                    "s_1" to moneyOf(20_00L, USD),
                    "s_2" to moneyOf(20_00L, USD),
                    "s_3" to moneyOf(20_00L, USD),
                ),
            ),
        )

        // 1% of each $20 package is under the $1.00 minimum, so all three are floored
        assertThat(response.shipmentInsuranceRate!!.insuranceCost).isEqualTo(moneyOf(3_00L, CurrencyUnit.USD))
    }

    @Test
    fun `GetShipmentInsuranceRate throws when a package value is not positive`() {
        sessionDataProvider.set(BasicUser(), brandToken = Token.generate<TokenType.BRAND>())

        assertThatThrownBy {
            getShipmentInsuranceRate(
                GetShipmentInsuranceRateRpcRequest(
                    grossBrandTotal = moneyOf(20_00L, USD),
                    packageValueByVendorReference = mapOf("s_1" to moneyOf(0L, USD)),
                ),
            )
        }.isBadRequest("Package value must be greater than 0 for all packages")
    }

    @Test
    fun `GetShipmentInsuranceRate throws when a package value is not in the order currency`() {
        sessionDataProvider.set(BasicUser(), brandToken = Token.generate<TokenType.BRAND>())

        assertThatThrownBy {
            getShipmentInsuranceRate(
                GetShipmentInsuranceRateRpcRequest(
                    grossBrandTotal = moneyOf(200_00L, USD),
                    packageValueByVendorReference = mapOf(
                        "s_1" to moneyOf(100_00L, USD),
                        "s_2" to moneyOf(100_00L, EUR),
                    ),
                ),
            )
        }.isBadRequest("Package value currency must match the order's currency")
    }

    @Test
    fun `getting insurance rates show global opt-in banner`() {
        val brandToken = shippingBrandSeeder.create()

        sessionDataProvider.set(BasicUser(), brandToken = brandToken)
        val response = getShipmentInsuranceRate(
            GetShipmentInsuranceRateRpcRequest(
                grossBrandTotal = moneyOf(20_00L, USD),
            ),
        )

        assertThat(response.showGlobalInsuranceOptInBanner).isTrue()
    }

    @Test
    fun `insurance global opt-in banner is disabled once the dismissal milestone is set`() {
        val brandToken = shippingBrandMilestoneSeeder.create(
            milestone = BRAND_DISMISSED_GLOBAL_INSURANCE_OPT_IN_BANNER,
        )

        sessionDataProvider.set(BasicUser(), brandToken = brandToken)
        val response = getShipmentInsuranceRate(
            GetShipmentInsuranceRateRpcRequest(
                grossBrandTotal = moneyOf(20_00L, USD),
            ),
        )

        assertThat(response.showGlobalInsuranceOptInBanner).isFalse()
    }

    @Test
    fun `insurance global opt-in banner is disabled once it has been seen 3 times`() {
        val brandToken = shippingBrandMilestoneSeeder.create(
            milestone = BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER,
            count = 3,
        )

        sessionDataProvider.set(BasicUser(), brandToken = brandToken)
        val response = getShipmentInsuranceRate(
            GetShipmentInsuranceRateRpcRequest(
                grossBrandTotal = moneyOf(20_00L, USD),
            ),
        )

        assertThat(response.showGlobalInsuranceOptInBanner).isFalse()
    }

    @Test
    fun `insurance global opt-in banner is disabled if global insurance is enabled for the brand`() {
        val brandToken = shippingBrandSeeder.create()
        transactor.callPrimary { session ->
            brandShippingPreferenceFactory.create(
                session = session,
                brandToken = brandToken,
                // note: this column name is inverted and means insurance is enabled by default
                shippingInsuranceDisabledByDefault = true,
            )
        }

        sessionDataProvider.set(BasicUser(), brandToken = brandToken)
        val response = getShipmentInsuranceRate(
            GetShipmentInsuranceRateRpcRequest(
                grossBrandTotal = moneyOf(20_00L, USD),
            ),
        )

        assertThat(response.showGlobalInsuranceOptInBanner).isFalse()
    }

    private fun getShipmentInsuranceRate(
        request: GetShipmentInsuranceRateRpcRequest,
    ): GetShipmentInsuranceRateRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            shippingRPCServiceApisClient.GetShipmentInsuranceRate(request)
        }
}
