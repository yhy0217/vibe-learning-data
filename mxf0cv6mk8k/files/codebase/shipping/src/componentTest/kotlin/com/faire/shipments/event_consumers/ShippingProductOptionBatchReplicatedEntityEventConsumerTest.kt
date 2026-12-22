package com.faire.shipments.event_consumers

import com.faire.address.Country
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductOptionEvent.ProductVariation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.FakeRedisOnlyCacheProvider
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.SecretString
import com.faire.persistence.SqlStatementCountTestModule
import com.faire.persistence.SqlStatementCounter
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.settings.FakeSettings
import com.faire.settings.FulfillmentSetting
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202
import com.faire.settings.Settings
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.cache.FbfBrandReplicationCacheHibernateModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.DbShippingProductOption
import com.faire.shipping.persistence.DbShippingProductOptionTable
import com.faire.shipping.persistence.ShippingProductReplicationEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val OPTION_NAME = "Blue / Large"
private const val BACKFILL_OPTION_NAME = "Navy / Large"
private const val UPDATED_OPTION_NAME = "Green / Medium"
private const val STALE_OPTION_NAME = "Stale Option"
private const val BRAND_CODE = "SKU-001"
private const val UPDATED_BRAND_CODE = "SKU-002"
private const val GTIN_CODE = "0123456789012"
private const val UPDATED_GTIN_CODE = "9876543210987"
private const val TARIFF_CODE = "6912.00.48"
private const val UPDATED_TARIFF_CODE = "6912.00.50"
private const val PREDICTED_TARIFF_CODE = "6912.00.49"
private const val UPDATED_PREDICTED_TARIFF_CODE = "6912.00.51"
private const val SIZE_NAME = "Size"
private const val LARGE_VALUE = "Large"
private const val USD = "USD"
private const val LOWERCASE_USD = "usd"
private const val EUR = "EUR"
private const val CAD = "CAD"
private const val BLANK_CURRENCY = "   "
private const val INVALID_CURRENCY = "INVALID"
private const val USA_GEO_KEY = "country:USA"
private const val EU_GEO_KEY = "countryGroup:EUROPEAN_UNION"
private const val GBR_GEO_KEY = "country:GBR"
private const val CAN_GEO_KEY = "country:CAN"
private const val AUS_GEO_KEY = "country:AUS"
private const val DEU_GEO_KEY = "country:DEU"
private const val FRA_GEO_KEY = "country:FRA"
private const val USA_PRICE_CENTS = 1200L
private const val UPDATED_USA_PRICE_CENTS = 1550L
private const val EU_PRICE_CENTS = 1100L
private const val CAN_PRICE_CENTS = 2100L
private const val RETAIL_PRICE_CENTS = 2400L
private const val DUPLICATE_PRICE_CENTS = 9999L
private const val ZERO_PRICE_CENTS = 0L
private const val INITIAL_BATCH_PRICE_BASE_CENTS = 1000L
private const val UPDATED_BATCH_PRICE_BASE_CENTS = 2000L
private const val ENABLED_BUCKET = "enabled"
private val NOW = DateTime.parse("2026-12-02T00:00:00Z")

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@DisableInjectorCache
internal class ShippingProductOptionBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = createPersistenceRule()

    @Inject
    private lateinit var consumer: ShippingProductOptionBatchReplicatedEntityEventConsumer

    @Inject
    private lateinit var settings: FakeSettings

    @Inject
    private lateinit var credentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    @CrdbReadWrite
    private lateinit var crdbTransactor: Transactor

    @Inject
    @CrdbDefaultCustom
    private lateinit var customTransactor: Transactor

    @Inject
    private lateinit var sqlStatementCounter: SqlStatementCounter

    @Test
    fun `kill switch off drops option stream without writing to CRDB`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)
        settings.writeSingleValue(ENABLE_SHIPPING_PRODUCT_REPLICATION_261202, false)

        consumer.consumeBatch(listOf(buildOptionEvent(optionToken, productToken, brandToken)))

        crdbTransactor.callPrimaryReadOnly { session ->
            assertThat(findOptionOrNull(session, optionToken)).isNull()
        }
    }

    @Test
    fun `filters mixed batch by per-brand rollout and FBF brand membership`() {
        val enabledFbfBrand = Token.generate<BRAND>()
        val enabledNonFbfBrand = Token.generate<BRAND>()
        val disabledFbfBrand = Token.generate<BRAND>()
        seedFulfillmentCredentials(enabledFbfBrand)
        seedFulfillmentCredentials(disabledFbfBrand)

        settings.writeConfiguration(ENABLE_SHIPPING_PRODUCT_REPLICATION_261202) {
            segments {
                testSegment(ENABLED_BUCKET) { directValue { true } }
                default { directValue { false } }
            }
        }
        settings.override(enabledFbfBrand, ENABLE_SHIPPING_PRODUCT_REPLICATION_261202, ENABLED_BUCKET)
        settings.override(enabledNonFbfBrand, ENABLE_SHIPPING_PRODUCT_REPLICATION_261202, ENABLED_BUCKET)

        val productToken = Token.generate<PRODUCT>()
        val enabledOptionA = Token.generate<PRODUCT_OPTION>()
        val enabledOptionB = Token.generate<PRODUCT_OPTION>()
        val nonFbfOption = Token.generate<PRODUCT_OPTION>()
        val disabledBrandOption = Token.generate<PRODUCT_OPTION>()

        consumer.consumeBatch(
            listOf(
                buildOptionEvent(enabledOptionA, productToken, enabledFbfBrand),
                buildOptionEvent(nonFbfOption, productToken, enabledNonFbfBrand),
                buildOptionEvent(disabledBrandOption, productToken, disabledFbfBrand),
                buildOptionEvent(enabledOptionB, productToken, enabledFbfBrand),
            ),
        )

        crdbTransactor.callPrimaryReadOnly { session ->
            assertThat(findOptionOrNull(session, enabledOptionA)).isNotNull()
            assertThat(findOptionOrNull(session, enabledOptionB)).isNotNull()
            assertThat(findOptionOrNull(session, nonFbfOption)).isNull()
            assertThat(findOptionOrNull(session, disabledBrandOption)).isNull()
        }
    }

    @Test
    fun `inserts, skips no-ops, applies backfill, updates relevant fields, soft-deletes, and ignores stale versions`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)

        val initial = buildOptionEvent(optionToken, productToken, brandToken, version = 1L)
        consumer.consumeBatch(listOf(initial))
        val insertedDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val dbInserted = findOptionOrNull(session, optionToken)!!
            with(dbInserted) {
                assertThat(token).isEqualTo(optionToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(version).isEqualTo(0L)
                assertThat(name).isEqualTo(OPTION_NAME)
                assertThat(brandCode).isEqualTo(BRAND_CODE)
                assertThat(globalTradeItemNumber).isEqualTo(GTIN_CODE)
                assertThat(tariffCode).isEqualTo(TARIFF_CODE)
                assertThat(predictedTariffCode).isEqualTo(PREDICTED_TARIFF_CODE)
                assertThat(hasTesters).isTrue()
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            }
            dbInserted.version
        }

        consumer.consumeBatch(listOf(initial.copy(version = 1L, state = Product.State.SALES_PAUSED)))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterSameVersionNoOp = findOptionOrNull(session, optionToken)!!
            with(dbAfterSameVersionNoOp) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(version).isEqualTo(insertedDbVersion)
            }
        }

        consumer.consumeBatch(listOf(initial.copy(version = 2L, state = Product.State.SALES_PAUSED)))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterHigherVersionNoOp = findOptionOrNull(session, optionToken)!!
            with(dbAfterHigherVersionNoOp) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(version).isEqualTo(insertedDbVersion)
            }
        }

        val backfilled = initial.copy(version = 1L, name = BACKFILL_OPTION_NAME)
        consumer.consumeBatch(listOf(backfilled))
        val backfilledDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterBackfill = findOptionOrNull(session, optionToken)!!
            with(dbAfterBackfill) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(version).isGreaterThan(insertedDbVersion)
                assertThat(name).isEqualTo(BACKFILL_OPTION_NAME)
            }
            dbAfterBackfill.version
        }

        val relevantUpdate = backfilled.copy(
            version = 3L,
            name = UPDATED_OPTION_NAME,
            brandCode = UPDATED_BRAND_CODE,
            hasTesters = false,
        )
        consumer.consumeBatch(listOf(relevantUpdate))
        val updatedDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterUpdate = findOptionOrNull(session, optionToken)!!
            with(dbAfterUpdate) {
                assertThat(sourceVersion).isEqualTo(3L)
                assertThat(version).isGreaterThan(backfilledDbVersion)
                assertThat(name).isEqualTo(UPDATED_OPTION_NAME)
                assertThat(brandCode).isEqualTo(UPDATED_BRAND_CODE)
                assertThat(hasTesters).isFalse()
            }
            dbAfterUpdate.version
        }

        consumer.consumeBatch(
            listOf(relevantUpdate.copy(version = 4L, lifecycleState = Product.LifecycleState.SOFT_DELETED)),
        )
        val softDeletedDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterSoftDelete = findOptionOrNull(session, optionToken)!!
            with(dbAfterSoftDelete) {
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(version).isGreaterThan(updatedDbVersion)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            }
            dbAfterSoftDelete.version
        }

        consumer.consumeBatch(listOf(initial.copy(version = 3L, name = STALE_OPTION_NAME)))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterStale = findOptionOrNull(session, optionToken)!!
            with(dbAfterStale) {
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(version).isEqualTo(softDeletedDbVersion)
                assertThat(name).isEqualTo(UPDATED_OPTION_NAME)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            }
        }
    }

    @Test
    fun `updates remaining parent fields, treats null and false hasTesters as equivalent, and skips child fields`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)

        val initial = buildOptionEvent(optionToken, productToken, brandToken, version = 1L, hasTesters = null)
        val dbInserted = consumeAndRead(initial)
        assertThat(dbInserted.hasTesters).isFalse()

        val dbAfterChildAndNullFalseNoOp = consumeAndRead(
            initial.copy(
                version = 2L,
                hasTesters = false,
                productVariations = listOf(
                    ProductVariation(name = SIZE_NAME, value = LARGE_VALUE, type = ProductVariationType.SIZE),
                ),
            ),
        )
        assertThat(dbAfterChildAndNullFalseNoOp.sourceVersion).isEqualTo(1L)
        assertThat(dbAfterChildAndNullFalseNoOp.version).isEqualTo(dbInserted.version)

        val gtinEvent = initial.copy(version = 3L, globalTradeItemNumber = GlobalTradeItemNumber(UPDATED_GTIN_CODE))
        with(consumeAndRead(gtinEvent)) {
            assertThat(sourceVersion).isEqualTo(3L)
            assertThat(globalTradeItemNumber).isEqualTo(UPDATED_GTIN_CODE)
        }

        val tariffEvent = gtinEvent.copy(version = 4L, tariffCode = UPDATED_TARIFF_CODE)
        with(consumeAndRead(tariffEvent)) {
            assertThat(sourceVersion).isEqualTo(4L)
            assertThat(tariffCode).isEqualTo(UPDATED_TARIFF_CODE)
        }

        val predictedTariffEvent = tariffEvent.copy(version = 5L, predictedTariffCode = UPDATED_PREDICTED_TARIFF_CODE)
        with(consumeAndRead(predictedTariffEvent)) {
            assertThat(sourceVersion).isEqualTo(5L)
            assertThat(predictedTariffCode).isEqualTo(UPDATED_PREDICTED_TARIFF_CODE)
        }

        val nullableClearedEvent = predictedTariffEvent.copy(
            version = 6L,
            brandCode = null,
            globalTradeItemNumber = null,
            tariffCode = null,
            predictedTariffCode = null,
        )
        with(consumeAndRead(nullableClearedEvent)) {
            assertThat(sourceVersion).isEqualTo(6L)
            assertThat(brandCode).isNull()
            assertThat(globalTradeItemNumber).isNull()
            assertThat(tariffCode).isNull()
            assertThat(predictedTariffCode).isNull()
        }

        val testersEnabledEvent = nullableClearedEvent.copy(version = 7L, hasTesters = true)
        with(consumeAndRead(testersEnabledEvent)) {
            assertThat(sourceVersion).isEqualTo(7L)
            assertThat(hasTesters).isTrue()
        }

        val testersDisabledEvent = testersEnabledEvent.copy(version = 8L, hasTesters = false)
        val dbAfterTestersDisabled = consumeAndRead(testersDisabledEvent)
        assertThat(dbAfterTestersDisabled.sourceVersion).isEqualTo(8L)
        assertThat(dbAfterTestersDisabled.hasTesters).isFalse()

        val dbAfterNullNoOp = consumeAndRead(testersDisabledEvent.copy(version = 9L, hasTesters = null))
        assertThat(dbAfterNullNoOp.sourceVersion).isEqualTo(8L)
        assertThat(dbAfterNullNoOp.version).isEqualTo(dbAfterTestersDisabled.version)
    }

    @Test
    fun `replicates, skips no-ops, updates, deletes removed, and clears option prices`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)

        val initial = buildOptionEvent(
            optionToken = optionToken,
            productToken = productToken,
            brandToken = brandToken,
            version = 1L,
            prices = listOf(
                countryPrice(ISO3166Alpha3.USA, USA_PRICE_CENTS, USD),
                ProductOption.Price(
                    geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    wholesalePrice = FaireMoney(amountCents = EU_PRICE_CENTS, currency = EUR),
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.GBR),
                    wholesalePrice = null,
                    retailPrice = FaireMoney(amountCents = RETAIL_PRICE_CENTS, currency = USD),
                ),
            ),
        )
        consumer.consumeBatch(listOf(initial))

        val insertedDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val dbInserted = findOptionOrNull(session, optionToken)!!
            val dbPrices = dbInserted.prices.associateBy { it.geoKey }
            assertThat(dbPrices.keys).containsExactlyInAnyOrder(USA_GEO_KEY, EU_GEO_KEY, GBR_GEO_KEY)
            with(dbPrices.getValue(USA_GEO_KEY)) {
                assertThat(country).isEqualTo(Country.USA)
                assertThat(countryGroup).isNull()
                assertThat(wholesalePriceCents).isEqualTo(USA_PRICE_CENTS)
                assertThat(currency).isEqualTo(CurrencyUnit.USD)
            }
            with(dbPrices.getValue(EU_GEO_KEY)) {
                assertThat(country).isNull()
                assertThat(countryGroup).isEqualTo(CountryGroup.EUROPEAN_UNION)
                assertThat(wholesalePriceCents).isEqualTo(EU_PRICE_CENTS)
                assertThat(currency).isEqualTo(CurrencyUnit.EUR)
            }
            with(dbPrices.getValue(GBR_GEO_KEY)) {
                assertThat(country).isEqualTo(Country.GBR)
                assertThat(wholesalePriceCents).isNull()
                assertThat(currency).isNull()
            }
            dbInserted.version
        }

        consumer.consumeBatch(listOf(initial.copy(version = 2L, state = Product.State.SALES_PAUSED)))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterNoOp = findOptionOrNull(session, optionToken)!!
            with(dbAfterNoOp) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(version).isEqualTo(insertedDbVersion)
            }
        }

        val updated = initial.copy(
            version = 3L,
            prices = listOf(
                countryPrice(ISO3166Alpha3.USA, UPDATED_USA_PRICE_CENTS, USD),
                countryPrice(ISO3166Alpha3.CAN, CAN_PRICE_CENTS, CAD),
            ),
        )
        consumer.consumeBatch(listOf(updated))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterUpdate = findOptionOrNull(session, optionToken)!!
            assertThat(dbAfterUpdate.sourceVersion).isEqualTo(3L)
            val dbPrices = dbAfterUpdate.prices.associateBy { it.geoKey }
            assertThat(dbPrices.keys).containsExactlyInAnyOrder(USA_GEO_KEY, CAN_GEO_KEY)
            assertThat(dbPrices.getValue(USA_GEO_KEY).wholesalePriceCents).isEqualTo(UPDATED_USA_PRICE_CENTS)
            with(dbPrices.getValue(CAN_GEO_KEY)) {
                assertThat(country).isEqualTo(Country.CAN)
                assertThat(wholesalePriceCents).isEqualTo(CAN_PRICE_CENTS)
                assertThat(currency).isEqualTo(CurrencyUnit.CAD)
            }
        }

        consumer.consumeBatch(listOf(updated.copy(version = 4L, prices = listOf())))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterClear = findOptionOrNull(session, optionToken)!!
            with(dbAfterClear) {
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(prices).isEmpty()
            }
        }
    }

    @Test
    fun `normalizes option prices and skips equivalent payloads while updating currency or geoKey changes`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)

        val initial = buildOptionEvent(
            optionToken = optionToken,
            productToken = productToken,
            brandToken = brandToken,
            version = 1L,
            prices = buildEdgeCaseNormalizationPrices(),
        )
        consumer.consumeBatch(listOf(initial))

        val insertedDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val dbInserted = findOptionOrNull(session, optionToken)!!
            val dbPrices = dbInserted.prices.associateBy { it.geoKey }
            assertThat(dbPrices.keys).containsExactlyInAnyOrder(
                USA_GEO_KEY,
                GBR_GEO_KEY,
                AUS_GEO_KEY,
                CAN_GEO_KEY,
                DEU_GEO_KEY,
                FRA_GEO_KEY,
            )
            with(dbPrices.getValue(USA_GEO_KEY)) {
                assertThat(country).isEqualTo(Country.USA)
                assertThat(countryGroup).isNull()
                assertThat(wholesalePriceCents).isEqualTo(USA_PRICE_CENTS)
                assertThat(currency).isEqualTo(CurrencyUnit.USD)
            }
            with(dbPrices.getValue(GBR_GEO_KEY)) {
                assertThat(wholesalePriceCents).isEqualTo(ZERO_PRICE_CENTS)
                assertThat(currency).isEqualTo(CurrencyUnit.USD)
            }
            listOf(AUS_GEO_KEY, CAN_GEO_KEY, DEU_GEO_KEY, FRA_GEO_KEY).forEach { geoKey ->
                assertThat(dbPrices.getValue(geoKey).wholesalePriceCents).isNull()
                assertThat(dbPrices.getValue(geoKey).currency).isNull()
            }
            dbInserted.version
        }

        val singleUsaEvent = initial.copy(
            version = 2L,
            prices = listOf(countryPrice(ISO3166Alpha3.USA, USA_PRICE_CENTS, USD)),
        )
        val dbAfterSingleUsa = consumeAndRead(singleUsaEvent)
        assertThat(dbAfterSingleUsa.sourceVersion).isEqualTo(2L)

        val equivalentPrices = listOf(
            ProductOption.Price(geoConstraint = null, wholesalePrice = FaireMoney(USA_PRICE_CENTS, USD)),
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                wholesalePrice = FaireMoney(amountCents = USA_PRICE_CENTS, currency = LOWERCASE_USD),
                retailPrice = FaireMoney(amountCents = RETAIL_PRICE_CENTS, currency = USD),
            ),
            countryPrice(ISO3166Alpha3.USA, DUPLICATE_PRICE_CENTS, USD),
        )
        val dbAfterEquivalentNoOp = consumeAndRead(singleUsaEvent.copy(version = 3L, prices = equivalentPrices))
        assertThat(dbAfterEquivalentNoOp.sourceVersion).isEqualTo(2L)
        assertThat(dbAfterEquivalentNoOp.version).isEqualTo(dbAfterSingleUsa.version)

        val cadPrice = countryPrice(ISO3166Alpha3.USA, USA_PRICE_CENTS, CAD)
        consumer.consumeBatch(listOf(singleUsaEvent.copy(version = 4L, prices = listOf(cadPrice))))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterCurrencyChange = findOptionOrNull(session, optionToken)!!
            assertThat(dbAfterCurrencyChange.sourceVersion).isEqualTo(4L)
            assertThat(dbAfterCurrencyChange.prices.single().currency).isEqualTo(CurrencyUnit.CAD)
        }

        val canPrice = countryPrice(ISO3166Alpha3.CAN, USA_PRICE_CENTS, CAD)
        consumer.consumeBatch(listOf(singleUsaEvent.copy(version = 5L, prices = listOf(canPrice))))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterGeoSwap = findOptionOrNull(session, optionToken)!!
            assertThat(dbAfterGeoSwap.sourceVersion).isEqualTo(5L)
            assertThat(dbAfterGeoSwap.prices.map { it.geoKey }).containsExactly(CAN_GEO_KEY)
            assertThat(dbAfterGeoSwap.version).isGreaterThan(insertedDbVersion)
        }
    }

    @Test
    fun `batch-fetches option prices without N+1 selects`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        seedFulfillmentCredentials(brandToken)

        val optionTokens = List(5) { Token.generate<PRODUCT_OPTION>() }
        val initialEvents = optionTokens.mapIndexed { index, optionToken ->
            buildOptionEvent(
                optionToken = optionToken,
                productToken = productToken,
                brandToken = brandToken,
                version = 1L,
                prices = listOf(countryPrice(ISO3166Alpha3.USA, INITIAL_BATCH_PRICE_BASE_CENTS + index, USD)),
            )
        }
        consumer.consumeBatch(initialEvents)

        val updateEvents = initialEvents.mapIndexed { index, event ->
            event.copy(
                version = 2L,
                prices = listOf(countryPrice(ISO3166Alpha3.USA, UPDATED_BATCH_PRICE_BASE_CENTS + index, USD)),
            )
        }
        val counted = sqlStatementCounter.count { consumer.consumeBatch(updateEvents) }

        assertThat(counted.selects).isEqualTo(2)
        val persistedByIndex = crdbTransactor.callPrimaryReadOnly { session ->
            val dbOptionsByToken = session.createYawnCriteria(DbShippingProductOptionTable) {
                addIn(it.token, optionTokens)
            }.list().associateBy { it.token }
            optionTokens.mapIndexed { index, optionToken ->
                val dbOption = dbOptionsByToken.getValue(optionToken)
                Triple(index, dbOption.sourceVersion, dbOption.prices.single().wholesalePriceCents)
            }
        }
        assertThat(persistedByIndex).hasSize(optionTokens.size).allSatisfy { (index, sourceVersion, priceCents) ->
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(priceCents).isEqualTo(UPDATED_BATCH_PRICE_BASE_CENTS + index)
        }
    }

    private fun createPersistenceRule(): FaireTestRule {
        return FaireCockroachDbPersistenceTestRule.Builder()
            .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
            .extraModules(
                TestCrdbDefaultCustomModuleAddOn,
                FulfillmentEntitiesModule,
                FbfBrandReplicationCacheHibernateModule,
                ShippingProductReplicationEntitiesModule,
                ShippingCatalogsEntitiesModule,
                ShippingCrdbSchemaSuppressionsModule,
                TestWriteModeAdjudicatorModule,
                SqlStatementCountTestModule,
            )
            .apply { overrideModules = listOf(TestProductOptionReplicationSupportModule) }
            .build()
    }

    private fun seedFulfillmentCredentials(brandToken: Token<BRAND>) {
        customTransactor.callPrimary { session ->
            credentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access-token"),
                refreshToken = SecretString("refresh-token"),
                accessTokenExpiresAt = NOW.plusDays(30),
                refreshTokenExpiresAt = NOW.plusDays(90),
                vendorChannelId = "12345",
            )
        }
    }

    private fun countryPrice(country: ISO3166Alpha3, amountCents: Long, currency: String): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = GeoConstraint(country = country),
            wholesalePrice = FaireMoney(amountCents = amountCents, currency = currency),
        )
    }

    private fun buildEdgeCaseNormalizationPrices(): List<ProductOption.Price> {
        val lowercaseUsdMoney = FaireMoney(amountCents = USA_PRICE_CENTS, currency = LOWERCASE_USD)
        return listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(
                    country = ISO3166Alpha3.USA,
                    countryGroup = CountryGroup.EUROPEAN_UNION,
                ),
                wholesalePrice = lowercaseUsdMoney,
            ),
            countryPrice(ISO3166Alpha3.GBR, ZERO_PRICE_CENTS, USD),
            countryPrice(ISO3166Alpha3.USA, DUPLICATE_PRICE_CENTS, USD),
            ProductOption.Price(geoConstraint = null, wholesalePrice = lowercaseUsdMoney),
            ProductOption.Price(geoConstraint = GeoConstraint(), wholesalePrice = lowercaseUsdMoney),
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.AUS),
                wholesalePrice = FaireMoney(amountCents = null, currency = USD),
            ),
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.CAN),
                wholesalePrice = FaireMoney(amountCents = USA_PRICE_CENTS, currency = null),
                retailPrice = FaireMoney(amountCents = RETAIL_PRICE_CENTS, currency = USD),
            ),
            countryPrice(ISO3166Alpha3.DEU, USA_PRICE_CENTS, BLANK_CURRENCY),
            countryPrice(ISO3166Alpha3.FRA, USA_PRICE_CENTS, INVALID_CURRENCY),
        )
    }

    private fun consumeAndRead(event: ProductOptionEvent): DbShippingProductOption {
        consumer.consumeBatch(listOf(event))
        return crdbTransactor.callPrimaryReadOnly { session ->
            findOptionOrNull(session, event.token)!!
        }
    }

    private fun findOptionOrNull(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
    ): DbShippingProductOption? {
        return session.createYawnCriteria(DbShippingProductOptionTable) {
            addEq(it.token, optionToken)
        }.uniqueResult()
    }

    private fun buildOptionEvent(
        optionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        version: Long = 1L,
        name: String = OPTION_NAME,
        hasTesters: Boolean? = true,
        prices: List<ProductOption.Price> = listOf(),
    ): ProductOptionEvent {
        return ProductOptionEvent(
            token = optionToken,
            version = version,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            productToken = productToken,
            brandCode = BRAND_CODE,
            globalTradeItemNumber = GlobalTradeItemNumber(GTIN_CODE),
            prices = prices,
            name = name,
            brandToken = brandToken,
            tariffCode = TARIFF_CODE,
            predictedTariffCode = PREDICTED_TARIFF_CODE,
            hasTesters = hasTesters,
            productVariations = listOf(),
        )
    }
}

private object TestProductOptionReplicationSupportModule : KAbstractModule() {
    @Provides
    @Singleton
    fun provideFakeSettings(): FakeSettings = FakeSettings.create(definitions = setOf(FulfillmentSetting))

    @Provides
    @Singleton
    fun provideSettings(fakeSettings: FakeSettings): Settings = fakeSettings

    @Provides
    @Singleton
    fun provideRedisOnlyCacheProvider(): RedisOnlyCacheProvider = FakeRedisOnlyCacheProvider()
}
