package com.faire.catalogs.bulk_products

import com.faire.catalogs.CatalogsComponentTestModule
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_LOG_ITERATOR_GET_PRODUCT_NAMES_FROM_DB
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogIterator
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.pricing_parity.CatalogProductDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.FakeWireCache
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageUpdater
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val DOCUMENT_ID = "test-doc"
private const val UPLOAD_ROW = 2
private const val PAGE_SIZE = 10

@MiskTest(startService = false)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EntityLevelBulkProductImportRunLogIteratorReplicaLagTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(CatalogsComponentTestModule)
            install(CatalogsSchemaValidatorModule)
            install(CatalogsProductsPersistenceModule)
            install(CatalogsBulkProductsEntitiesModule)
            install(LocalizableStringReadModule)
            install(NoopStringTranslatorModule)
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }

    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var settings: Settings
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var runFactory: DbCatalogsBulkProductImportRun.Factory
    @Inject private lateinit var logFactory: DbBulkProductImportRunLogFactory
    @Inject private lateinit var productSeeder: CatalogProductDbSeeder

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `uses the primary for the full name and keeps the key on a second miss`(overlay: Boolean) {
        val brandToken = Token.generate<BRAND>()
        val runToken = seedRun(brandToken)
        val productToken = Token.generate<PRODUCT>()
        val missingToken = Token.generate<PRODUCT>()
        val name = "a".repeat(255)
        val missingName = "b".repeat(255)
        seedLog(runToken, productToken, name, UPLOAD_ROW)
        seedLog(runToken, missingToken, missingName, UPLOAD_ROW + 1)
        val laggingReplica = FakeLaggingTransactor(transactor) {
            productSeeder.seed(brandToken = brandToken, productToken = productToken, name = name)
        }

        val logs = readLogs(laggingReplica, brandToken, runToken, overlay).associateBy { it.productToken }

        with(logs.getValue(productToken.id)) {
            assertThat(productName).isEqualTo(name)
            assertThat(productLifecycleState).isEqualTo(DRAFT.takeIf { overlay })
        }
        with(logs.getValue(missingToken.id)) {
            assertThat(productName).isEqualTo(missingName.take(100))
            assertThat(productLifecycleState).isEqualTo(PUBLISHED.takeIf { overlay })
        }
        assertThat(laggingReplica.primaryReads).isEqualTo(1)
    }

    @Test
    fun `does not read the primary when the replica has the product`() {
        val brandToken = Token.generate<BRAND>()
        val runToken = seedRun(brandToken)
        val productToken = Token.generate<PRODUCT>()
        val name = "a".repeat(100)
        productSeeder.seed(brandToken = brandToken, productToken = productToken, name = name)
        seedLog(runToken, productToken, "old name", UPLOAD_ROW)
        val replica = FakeLaggingTransactor(transactor)

        assertThat(readLogs(replica, brandToken, runToken, overlay = false).single().productName).isEqualTo(name)
        assertThat(replica.primaryReads).isEqualTo(0)
    }

    private fun seedRun(brandToken: Token<BRAND>): Token<BULK_PRODUCT_IMPORT_RUN> {
        return transactor.callPrimary { session ->
            val dbRun = runFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandToken,
                documentId = DOCUMENT_ID,
                userToken = Token.generate(),
                type = BULK_UPLOADER,
            )
            dbRun.status = COMPLETE
            session.update(dbRun)
            dbRun.token
        }
    }

    private fun seedLog(runToken: Token<BULK_PRODUCT_IMPORT_RUN>, productToken: Token<PRODUCT>, name: String, rowNumber: Int) {
        transactor.callPrimary { session ->
            logFactory.createRowSuccessLog(
                session = session,
                bulkProductImportRunToken = runToken,
                rowNumber = rowNumber,
                rowKey = name,
                rootEntityToken = productToken.id,
                action = ENTITY_CREATED,
            )
        }
    }

    private fun readLogs(
        readTransactor: Transactor,
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        overlay: Boolean,
    ): List<EntityLevelBulkProductImportRunLog> {
        settingsMutator.writeSingleValue(BULK_LOG_ITERATOR_GET_PRODUCT_NAMES_FROM_DB, true)
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, overlay)
        return EntityLevelBulkProductImportRunLogIterator(
            transactor = readTransactor,
            wireCache = FakeWireCache(),
            settings = settings,
            brandToken = brandToken,
            bulkProductImportRunToken = runToken,
            pageSize = PAGE_SIZE,
        ).next()
    }
}

private class FakeLaggingTransactor(
    private val delegate: Transactor,
    private var afterFirstReplicaRead: () -> Unit = {},
) : Transactor by delegate {
    var primaryReads: Int = 0
        private set

    override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T {
        val result = delegate.callReplicaReadOnly(block)
        afterFirstReplicaRead()
        afterFirstReplicaRead = {}
        return result
    }

    override fun <T> callPrimaryReadOnly(retryStrategy: TransactionRetryStrategy, block: KReadOnlySessionCall<T>): T {
        primaryReads++
        return delegate.callPrimaryReadOnly(retryStrategy, block)
    }
}
