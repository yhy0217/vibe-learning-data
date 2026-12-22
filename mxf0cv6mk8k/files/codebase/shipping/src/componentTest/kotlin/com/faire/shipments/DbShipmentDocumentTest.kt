package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.cache.FakeWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.shipping.ShipmentDocument
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DbShipmentDocumentTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withMigrationResourcePath("db/migration/com/faire/backend")
        .extraModules(
            EntitiesModule(DbShipmentDocument::class, DbShipmentDocumentBatch::class),
            DatabaseSelectorModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<WireAdapter>().toInstance(FakeWireAdapter)
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentDocumentFactory: DbShipmentDocument.Factory

    @Inject
    private lateinit var dbShipmentDocumentBatchFactory: DbShipmentDocumentBatch.Factory

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    fun `should be able to create a DbShipmentDocument entity with a DbShipmentDocumentBatch reference`() {
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val fileName = "file"
        val filePath = "path"

        val batchToken = transactor.callPrimary { session ->
            val dbShipmentDocumentBatch = dbShipmentDocumentBatchFactory.create(
                session = session,
                brandOrderToken = brandOrderToken,
            )
            dbShipmentDocumentFactory.create(
                session = session,
                dbShipmentDocumentBatch = dbShipmentDocumentBatch,
                type = ShipmentDocument.Type.TYPE_UNKNOWN,
                fileName = fileName,
                filePath = filePath,
                fileExtension = ShipmentDocument.Extension.PDF,
            )
            dbShipmentDocumentBatch.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocument = ShipmentDocumentQueries.findByBatchToken(
                session = session,
                shipmentDocumentBatchToken = batchToken,
                isDeleted = false,
            ).first()
            val shipmentDocument = wireAdapter.toWire(dbShipmentDocument)

            with(shipmentDocument) {
                assertThat(this.token).isEqualTo(dbShipmentDocument.token.id)
                assertThat(this.shipmentDocumentBatchToken).isEqualTo(batchToken.id)
                assertThat(this.type).isEqualTo(ShipmentDocument.Type.TYPE_UNKNOWN)
                assertThat(this.fileName).isEqualTo(fileName)
                assertThat(this.filePath).isEqualTo(filePath)
                assertThat(this.fileExtension).isEqualTo(ShipmentDocument.Extension.PDF)
                assertThat(this.isDeleted).isFalse()
            }

            val dbShipmentDocumentBatch = ShipmentDocumentBatchQueries.findByToken(session, batchToken)
            assertThat(dbShipmentDocumentBatch.brandOrderToken).isEqualTo(brandOrderToken)
        }
    }
}
