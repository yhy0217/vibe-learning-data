package com.faire.shipments.service

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_TEXAS
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.InvariantViolationMetric
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.admin.RuleResult
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.settings.ShippingMigrationSetting.MAIN_SHIPPING_WRITE_ENFORCEMENT_ENABLED
import com.faire.shipments.EasyPostPacking.Companion.V5
import com.faire.shipments.cost_prediction.BrandContactInfo
import com.faire.shipments.cost_prediction.RetailerContactInfo
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.OnlineModelEasyPostRatesRule
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.easypost.EasyPostEndShipperQueries
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.Action
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Optional

private const val BRAND_COMPANY = "Test Brand"
private const val BRAND_EMAIL = "brand@example.com"
private const val PHONE_NUMBER = "+1 555-555-555"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShippingServiceEndShipperWriteEnforcementTest {
    // TestShippingAppModule already installs the write validator (directly on MySQL, through TransactorRouterModule on
    // CRDB). Keep this module reusable so the test shares the injector of the other TestShippingAppModule tests in
    // this target. A separate injector re-registers its own listeners on the JVM-cached @CrdbDefaultCustom session
    // factory, and the reused injector's listener then reads this test's settings, including write enforcement.
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var onlineModelEasyPostRatesRule: OnlineModelEasyPostRatesRule

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()
    private val addressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setup() {
        RecordedMetrics.clear()
        easyPostServiceApi.reset()
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES,
            value = listOf(USA, GBR),
        )
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_usps_account_id",
                    carrier = "USPS",
                    supportsDomesticShipments = true,
                    allowedFromCountries = listOf(USA),
                ),
            ),
        )
        settingsMutator.writeSingleValue(MAIN_SHIPPING_WRITE_ENFORCEMENT_ENABLED, true)
    }

    @Test
    fun `estimate-driven EasyPost EndShipper creation routes by brand and records no invariant`() {
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(Optional.empty<Action>())),
        ) {
            onlineModelEasyPostRatesRule.evaluate(ruleParameter())
        }

        assertThat(easyPostServiceApi.lastCreateEndShipperRequest).isNotNull()
        transactor.callPrimaryReadOnly { session ->
            val dbEasyPostEndShipper = EasyPostEndShipperQueries.getEasyPostEndShipper(
                session = session,
                brandToken = brandToken,
            )
            assertThat(dbEasyPostEndShipper).isNotNull()
            assertThat(dbEasyPostEndShipper!!.endShipperId).isEqualTo(
                easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().options!!.end_shipper_id,
            )
        }

        for (key in INVARIANT_KEYS) {
            assertThatMetric(InvariantViolationMetric)
                .withLabels(
                    InvariantViolationMetric.Labels.REPORTING_AREA withValue ProductArea.DATABASE.name,
                    InvariantViolationMetric.Labels.KEY withValue key,
                )
                .recordedNoMetrics()
        }
    }

    private fun ruleParameter(): RatesAssistedShippingCostPredictionRuleParameter = RatesAssistedShippingCostPredictionRuleParameter(
        parentToken = "parent",
        token = "token",
        retailerToken = Token.generate<RETAILER>(),
        predictionTime = clock.currentDateTime(),
        baseShippingCostRuleResults = with(V5.brandOrderModelSet) {
            listOf(
                RuleResult(featureName = weightModel.modelFilenamePrefix, featureValue = 5.0),
                RuleResult(featureName = volumeModel.modelFilenamePrefix, featureValue = 1000.0),
                RuleResult(featureName = parcelsModel.modelFilenamePrefix, featureValue = 1.0),
                RuleResult(featureName = productOptionModel.weightSumFeatureName, featureValue = 5.0),
                RuleResult(featureName = productOptionModel.volumeSumFeatureName, featureValue = 1000.0),
            )
        },
        origin = USA_ADDRESS.copy(token = addressToken.id, phoneNumber = PHONE_NUMBER, iso3CountryCode = USA),
        destination = USA_ADDRESS_TEXAS.copy(iso3CountryCode = USA),
        brandToken = brandToken,
        productOptionFeatures = null,
        brandCurrency = CurrencyUnit.USD,
        isInternal = false,
        brandContactInfo = BrandContactInfo(company = BRAND_COMPANY, email = BRAND_EMAIL, phoneNumber = PHONE_NUMBER),
        retailerContactInfo = RetailerContactInfo(company = "Test Retailer", phoneNumber = PHONE_NUMBER),
    )
}

private val INVARIANT_KEYS = listOf(
    "db_selector.database_already_set",
    "migrating_entity_write_validator.not_in_scope.DbEasyPostEndShipper",
    "migrating_entity_write_validator.not_explicit.DbEasyPostEndShipper",
    "migrating_entity_write_validator.config_mismatch.DbEasyPostEndShipper",
    "migrating_entity_write_validator.mismatch.DbEasyPostEndShipper",
    "migrating_entity_write_validator.validation_threw",
)
