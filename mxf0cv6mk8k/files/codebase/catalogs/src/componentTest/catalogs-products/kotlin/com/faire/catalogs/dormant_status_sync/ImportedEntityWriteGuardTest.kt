package com.faire.catalogs.dormant_status_sync

import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.queries.ProductDormantStatusQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.dataimport.BlockWritesToImportedEntitiesModule
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

private const val BLOCKED_MESSAGE = "Preventing write for imported entity"

private val COMPUTED_AT = DateTime(2026, 1, 1, 12, 0, 0, 500)

private object ImportedEntityWriteGuardTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = WebConfig(port = 0),
                installJobPublisher = true,
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(EntitiesModule(DbCatalogProductDormantStatus::class))
        install(BlockWritesToImportedEntitiesModule)
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}

/**
 * That the guard is actually switched on for this table in catalogs. What the guard then does is
 * covered by `ImportedEntityWriteGuardTest` in `core-data-import`.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ImportedEntityWriteGuardTest {
    @MiskTestModule
    private val module = ImportedEntityWriteGuardTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var writeEnforcer: ImportedEntityWriteEnforcer

    @Test
    fun `a write to the dormant status table from outside the import path is blocked`() {
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy { saveDormantStatus(productToken) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining(BLOCKED_MESSAGE)

        assertThat(existsInDatabase(productToken)).isFalse()
        assertThat(TestErrorAppender.takeLastMessagesContaining(BLOCKED_MESSAGE)).hasSize(1)
    }

    @Test
    fun `a write to the dormant status table inside the allow scope succeeds`() {
        val productToken = Token.generate<PRODUCT>()

        writeEnforcer.allowImportedEntityWrites { saveDormantStatus(productToken) }

        assertThat(existsInDatabase(productToken)).isTrue()
    }

    private fun saveDormantStatus(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductDormantStatus(
                    productToken = productToken,
                    isDormantEligible = true,
                    computedAt = COMPUTED_AT,
                ),
            )
        }
    }

    private fun existsInDatabase(productToken: Token<PRODUCT>): Boolean =
        transactor.callPrimaryReadOnly { session ->
            ProductDormantStatusQueries.findByTokenOrNull(session, productToken) != null
        }
}
