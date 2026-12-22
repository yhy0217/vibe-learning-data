package com.faire.shipments.event_consumers

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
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
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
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
import com.faire.shipping.persistence.DbShippingProduct
import com.faire.shipping.persistence.DbShippingProductTable
import com.faire.shipping.persistence.ShippingProductReplicationEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val PRODUCT_NAME = "Ceramic Mug"
private const val BACKFILL_PRODUCT_NAME = "Glazed Mug"
private const val UPDATED_PRODUCT_NAME = "Stoneware Mug"
private const val PRODUCT_DESCRIPTION = "Handcrafted mug"
private const val ENABLED_BUCKET = "enabled"
private val NOW = DateTime.parse("2026-12-02T00:00:00Z")

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@DisableInjectorCache
internal class ShippingProductBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = createPersistenceRule()

    @Inject
    private lateinit var consumer: ShippingProductBatchReplicatedEntityEventConsumer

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

    @Test
    fun `kill switch off drops product stream without writing to CRDB`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        seedFulfillmentCredentials(brandToken)
        settings.writeSingleValue(ENABLE_SHIPPING_PRODUCT_REPLICATION_261202, false)

        consumer.consumeBatch(listOf(buildProductEvent(productToken, brandToken)))

        crdbTransactor.callPrimaryReadOnly { session ->
            assertThat(findProductOrNull(session, productToken)).isNull()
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

        val enabledProductA = Token.generate<PRODUCT>()
        val enabledProductB = Token.generate<PRODUCT>()
        val nonFbfProduct = Token.generate<PRODUCT>()
        val disabledBrandProduct = Token.generate<PRODUCT>()

        consumer.consumeBatch(
            listOf(
                buildProductEvent(enabledProductA, enabledFbfBrand),
                buildProductEvent(nonFbfProduct, enabledNonFbfBrand),
                buildProductEvent(disabledBrandProduct, disabledFbfBrand),
                buildProductEvent(enabledProductB, enabledFbfBrand),
            ),
        )

        crdbTransactor.callPrimaryReadOnly { session ->
            assertThat(findProductOrNull(session, enabledProductA)).isNotNull()
            assertThat(findProductOrNull(session, enabledProductB)).isNotNull()
            assertThat(findProductOrNull(session, nonFbfProduct)).isNull()
            assertThat(findProductOrNull(session, disabledBrandProduct)).isNull()
        }
    }

    @Test
    fun `inserts, skips irrelevant updates, updates relevant changes, transitions to SOFT_DELETED, and ignores stale versions`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        seedFulfillmentCredentials(brandToken)

        val initial = buildProductEvent(productToken, brandToken, version = 1L)
        consumer.consumeBatch(listOf(initial))

        val insertedDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val inserted = findProductOrNull(session, productToken)!!
            with(inserted) {
                assertThat(token).isEqualTo(productToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(name).isEqualTo(PRODUCT_NAME)
                assertThat(description).isEqualTo(PRODUCT_DESCRIPTION)
                assertThat(unitMultiplier).isEqualTo(2L)
                assertThat(madeInCountry).isEqualTo(Country.USA)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(allowSalesWhenOutOfStock).isTrue()
            }
            inserted.version
        }

        consumer.consumeBatch(listOf(initial.copy(version = 1L, score = 999L)))
        crdbTransactor.callPrimaryReadOnly { session ->
            with(findProductOrNull(session, productToken)!!) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(version).isEqualTo(insertedDbVersion)
            }
        }

        val sameVersionRelevant = initial.copy(version = 1L, name = BACKFILL_PRODUCT_NAME)
        consumer.consumeBatch(listOf(sameVersionRelevant))
        val backfilledDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val afterSameVersionRelevant = findProductOrNull(session, productToken)!!
            with(afterSameVersionRelevant) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(name).isEqualTo(BACKFILL_PRODUCT_NAME)
                assertThat(version).isGreaterThan(insertedDbVersion)
            }
            afterSameVersionRelevant.version
        }

        consumer.consumeBatch(listOf(sameVersionRelevant.copy(version = 2L, score = 500L, preorderable = true)))
        crdbTransactor.callPrimaryReadOnly { session ->
            with(findProductOrNull(session, productToken)!!) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(version).isEqualTo(backfilledDbVersion)
            }
        }

        val relevantUpdate = sameVersionRelevant.copy(
            version = 3L,
            name = UPDATED_PRODUCT_NAME,
            madeInCountry = Country.CAN,
            allowSalesWhenOutOfStock = false,
        )
        consumer.consumeBatch(listOf(relevantUpdate))
        crdbTransactor.callPrimaryReadOnly { session ->
            with(findProductOrNull(session, productToken)!!) {
                assertThat(sourceVersion).isEqualTo(3L)
                assertThat(name).isEqualTo(UPDATED_PRODUCT_NAME)
                assertThat(madeInCountry).isEqualTo(Country.CAN)
                assertThat(allowSalesWhenOutOfStock).isFalse()
            }
        }

        val softDeletedUpdate = relevantUpdate.copy(
            version = 4L,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )
        consumer.consumeBatch(listOf(softDeletedUpdate))
        crdbTransactor.callPrimaryReadOnly { session ->
            with(findProductOrNull(session, productToken)!!) {
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            }
        }

        consumer.consumeBatch(listOf(initial.copy(version = 2L, name = "Stale Name")))
        crdbTransactor.callPrimaryReadOnly { session ->
            with(findProductOrNull(session, productToken)!!) {
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(name).isEqualTo(UPDATED_PRODUCT_NAME)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            }
        }
    }

    @Test
    fun `hasRelevantChanges detects each relevant field individually and ignores non-relevant fields`() {
        val baseEvent = buildProductEvent(Token.generate<PRODUCT>(), Token.generate<BRAND>())
        val dbProduct = DbShippingProduct().apply { sync(baseEvent) }

        assertThat(dbProduct.hasRelevantChanges(baseEvent)).isFalse()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(name = UPDATED_PRODUCT_NAME))).isTrue()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(description = "Updated"))).isTrue()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(description = null))).isTrue()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(unitMultiplier = 6L))).isTrue()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(madeInCountry = Country.CAN))).isTrue()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(madeInCountry = null))).isTrue()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED))).isTrue()
        assertThat(dbProduct.hasRelevantChanges(baseEvent.copy(allowSalesWhenOutOfStock = false))).isTrue()

        assertThat(
            dbProduct.hasRelevantChanges(
                baseEvent.copy(
                    version = 99L,
                    score = 999L,
                    preorderable = true,
                    state = Product.State.SALES_PAUSED,
                    machineTranslatedEnglishName = "Translated",
                ),
            ),
        ).isFalse()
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
            )
            .apply { overrideModules = listOf(TestProductReplicationSupportModule) }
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

    private fun findProductOrNull(session: ReadSession, productToken: Token<PRODUCT>): DbShippingProduct? {
        return session.createYawnCriteria(DbShippingProductTable) {
            addEq(it.token, productToken)
        }.uniqueResult()
    }

    private fun buildProductEvent(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        version: Long = 1L,
        name: String = PRODUCT_NAME,
    ): ProductEvent {
        return ProductEvent(
            token = productToken,
            version = version,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            createdAt = NOW,
            brandToken = brandToken,
            preorderable = false,
            bestImage = null,
            score = 10L,
            makerBestSeller = false,
            taxonomyTypeToken = null,
            name = name,
            description = PRODUCT_DESCRIPTION,
            machineTranslatedEnglishName = null,
            machineTranslatedEnglishDescription = null,
            madeInCountry = Country.USA,
            hasActiveCustomizations = false,
            firstPurchasableAt = null,
            backorderedUntilDate = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            minOrderQuantity = 1L,
            perStyleMinOrderQuantity = 1L,
            unitMultiplier = 2L,
            allowSalesWhenOutOfStock = true,
            customizations = listOf(),
            testerPrices = listOf(),
            nonReturnableReason = null,
            custom = false,
            merchandisingType = Product.MerchandisingType.REGULAR,
        )
    }
}

private object TestProductReplicationSupportModule : KAbstractModule() {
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
