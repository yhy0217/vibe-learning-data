package com.faire.shipments.event_consumers

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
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
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior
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
import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferences
import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferencesTable
import com.faire.shipping.persistence.ShippingProductReplicationEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.tuple
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val BARCODE_ZEBRA = "FBF-BC-ZEBRA"
private const val BARCODE_MIDDLE = "FBF-BC-MIDDLE"
private const val BARCODE_ALPHA = "FBF-BC-ALPHA"
private const val ENABLED_BUCKET = "enabled"
private val NOW = DateTime.parse("2026-12-02T00:00:00Z")

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@DisableInjectorCache
internal class ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = createPersistenceRule()

    @Inject
    private lateinit var consumer: ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer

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
    fun `kill switch off drops fulfillment preferences stream without writing to CRDB`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)
        settings.writeSingleValue(ENABLE_SHIPPING_PRODUCT_REPLICATION_261202, false)

        consumer.consumeBatch(listOf(buildPreferencesEvent(optionToken, productToken, brandToken)))

        crdbTransactor.callPrimaryReadOnly { session ->
            assertThat(findPreferencesOrNull(session, optionToken)).isNull()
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
                buildPreferencesEvent(enabledOptionA, productToken, enabledFbfBrand),
                buildPreferencesEvent(nonFbfOption, productToken, enabledNonFbfBrand),
                buildPreferencesEvent(disabledBrandOption, productToken, disabledFbfBrand),
                buildPreferencesEvent(enabledOptionB, productToken, enabledFbfBrand),
            ),
        )

        crdbTransactor.callPrimaryReadOnly { session ->
            assertThat(findPreferencesOrNull(session, enabledOptionA)).isNotNull()
            assertThat(findPreferencesOrNull(session, enabledOptionB)).isNotNull()
            assertThat(findPreferencesOrNull(session, nonFbfOption)).isNull()
            assertThat(findPreferencesOrNull(session, disabledBrandOption)).isNull()
        }
    }

    @Test
    fun `inserts ordered barcodes, advances sourceVersion on unchanged updates, reorders, deletes removed, clears, and ignores stale versions`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)

        val initial = buildPreferencesEvent(
            optionToken = optionToken,
            productToken = productToken,
            brandToken = brandToken,
            version = 1L,
            barcodes = listOf(BARCODE_ZEBRA, BARCODE_ALPHA, BARCODE_ZEBRA),
        )
        consumer.consumeBatch(listOf(initial))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbInserted = findPreferencesOrNull(session, optionToken)!!
            with(dbInserted) {
                assertThat(productOptionToken).isEqualTo(optionToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(1L)
            }
            assertThat(dbInserted.barcodes)
                .extracting({ it.fulfillmentBarcode }, { it.ordering })
                .containsExactly(tuple(BARCODE_ZEBRA, 0), tuple(BARCODE_ALPHA, 1))
        }

        val backfilled = initial.copy(version = 1L, fulfillmentBarcodes = listOf(BARCODE_ALPHA, BARCODE_ZEBRA))
        consumer.consumeBatch(listOf(backfilled))
        val backfilledBarcodeVersions = crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterBackfill = findPreferencesOrNull(session, optionToken)!!
            assertThat(dbAfterBackfill.sourceVersion).isEqualTo(1L)
            assertThat(dbAfterBackfill.barcodes)
                .extracting({ it.fulfillmentBarcode }, { it.ordering })
                .containsExactly(tuple(BARCODE_ALPHA, 0), tuple(BARCODE_ZEBRA, 1))
            dbAfterBackfill.barcodes.map { it.version }
        }

        consumer.consumeBatch(
            listOf(
                backfilled.copy(
                    version = 2L,
                    fulfilledByFaireOutOfStockBehavior = null,
                    fulfillmentBarcodes = listOf(BARCODE_ALPHA, BARCODE_ZEBRA, BARCODE_ZEBRA),
                ),
            ),
        )
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterUnchangedUpdate = findPreferencesOrNull(session, optionToken)!!
            assertThat(dbAfterUnchangedUpdate.sourceVersion).isEqualTo(2L)
            assertThat(dbAfterUnchangedUpdate.barcodes)
                .extracting({ it.fulfillmentBarcode }, { it.ordering })
                .containsExactly(tuple(BARCODE_ALPHA, 0), tuple(BARCODE_ZEBRA, 1))
            assertThat(dbAfterUnchangedUpdate.barcodes.map { it.version }).isEqualTo(backfilledBarcodeVersions)
        }

        val updated = backfilled.copy(version = 3L, fulfillmentBarcodes = listOf(BARCODE_MIDDLE, BARCODE_ZEBRA))
        consumer.consumeBatch(listOf(updated))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterUpdate = findPreferencesOrNull(session, optionToken)!!
            assertThat(dbAfterUpdate.sourceVersion).isEqualTo(3L)
            assertThat(dbAfterUpdate.barcodes)
                .extracting({ it.fulfillmentBarcode }, { it.ordering })
                .containsExactly(tuple(BARCODE_MIDDLE, 0), tuple(BARCODE_ZEBRA, 1))
        }

        consumer.consumeBatch(listOf(updated.copy(version = 4L, fulfillmentBarcodes = listOf())))
        val clearedDbVersion = crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterClear = findPreferencesOrNull(session, optionToken)!!
            with(dbAfterClear) {
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(barcodes).isEmpty()
            }
            dbAfterClear.version
        }

        consumer.consumeBatch(listOf(updated.copy(version = 3L, fulfillmentBarcodes = listOf(BARCODE_ZEBRA))))
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterStale = findPreferencesOrNull(session, optionToken)!!
            with(dbAfterStale) {
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(version).isEqualTo(clearedDbVersion)
                assertThat(barcodes).isEmpty()
            }
        }
    }

    @Test
    fun `advances sourceVersion on unchanged higher-version event and rejects delayed older version`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCredentials(brandToken)

        val v1 = buildPreferencesEvent(
            optionToken = optionToken,
            productToken = productToken,
            brandToken = brandToken,
            version = 1L,
            barcodes = listOf(BARCODE_ALPHA),
        )
        consumer.consumeBatch(listOf(v1))
        consumer.consumeBatch(
            listOf(
                v1.copy(
                    version = 3L,
                    fulfilledByFaireOutOfStockBehavior =
                    FulfilledByFaireOutOfStockBehavior.CONTINUE_SELLING_BRAND_FULFILLED,
                ),
            ),
        )

        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterV3 = findPreferencesOrNull(session, optionToken)!!
            assertThat(dbAfterV3.sourceVersion).isEqualTo(3L)
            assertThat(dbAfterV3.barcodes)
                .extracting({ it.fulfillmentBarcode }, { it.ordering })
                .containsExactly(tuple(BARCODE_ALPHA, 0))
        }

        consumer.consumeBatch(listOf(v1.copy(version = 2L, fulfillmentBarcodes = listOf(BARCODE_ZEBRA))))

        crdbTransactor.callPrimaryReadOnly { session ->
            val dbAfterDelayedV2 = findPreferencesOrNull(session, optionToken)!!
            assertThat(dbAfterDelayedV2.sourceVersion).isEqualTo(3L)
            assertThat(dbAfterDelayedV2.barcodes)
                .extracting({ it.fulfillmentBarcode }, { it.ordering })
                .containsExactly(tuple(BARCODE_ALPHA, 0))
        }
    }

    @Test
    fun `batch-fetches child barcodes without N+1 selects`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        seedFulfillmentCredentials(brandToken)

        val optionTokens = List(5) { Token.generate<PRODUCT_OPTION>() }
        val initialEvents = optionTokens.mapIndexed { index, optionToken ->
            buildPreferencesEvent(
                optionToken = optionToken,
                productToken = productToken,
                brandToken = brandToken,
                barcodes = listOf("FBF-Z-$index", "FBF-A-$index"),
            )
        }
        consumer.consumeBatch(initialEvents)

        val updateEvents = initialEvents.mapIndexed { index, event ->
            event.copy(version = 2L, fulfillmentBarcodes = listOf("FBF-A-$index", "FBF-Z-$index"))
        }
        val counted = sqlStatementCounter.count { consumer.consumeBatch(updateEvents) }

        assertThat(counted.selects).isEqualTo(2)
        crdbTransactor.callPrimaryReadOnly { session ->
            val dbPreferencesByToken = session.createYawnCriteria(DbShippingProductOptionFulfillmentPreferencesTable) {
                addIn(it.productOptionToken, optionTokens)
            }.list().associateBy { it.productOptionToken }
            assertThat(optionTokens.withIndex()).allSatisfy { (index, optionToken) ->
                with(dbPreferencesByToken.getValue(optionToken)) {
                    assertThat(sourceVersion).isEqualTo(2L)
                    assertThat(barcodes)
                        .extracting({ it.fulfillmentBarcode }, { it.ordering })
                        .containsExactly(tuple("FBF-A-$index", 0), tuple("FBF-Z-$index", 1))
                }
            }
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
            .apply { overrideModules = listOf(TestFulfillmentPreferencesReplicationSupportModule) }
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

    private fun findPreferencesOrNull(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
    ): DbShippingProductOptionFulfillmentPreferences? {
        return session.createYawnCriteria(DbShippingProductOptionFulfillmentPreferencesTable) {
            addEq(it.productOptionToken, optionToken)
        }.uniqueResult()
    }

    private fun buildPreferencesEvent(
        optionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        version: Long = 1L,
        barcodes: List<String> = listOf(BARCODE_ZEBRA),
    ): ProductOptionFulfillmentPreferencesEvent {
        return ProductOptionFulfillmentPreferencesEvent(
            productOptionToken = optionToken,
            productToken = productToken,
            brandToken = brandToken,
            version = version,
            fulfilledByFaireOutOfStockBehavior = FulfilledByFaireOutOfStockBehavior.STOP_SELLING,
            fulfillmentBarcodes = barcodes,
        )
    }
}

private object TestFulfillmentPreferencesReplicationSupportModule : KAbstractModule() {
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
