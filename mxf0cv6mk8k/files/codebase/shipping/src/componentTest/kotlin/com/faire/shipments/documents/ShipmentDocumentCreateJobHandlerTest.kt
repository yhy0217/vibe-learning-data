package com.faire.shipments.documents

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipments.DbShipmentDocument
import com.faire.shipments.DbShipmentDocumentBatch
import com.faire.shipments.ShipmentDocumentQueries
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val FILE_NAME = "name"
private const val FILE_PATH = "path"

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentDocumentCreateJobHandlerTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withMigrationResourcePath("db/migration/com/faire/backend")
        .extraModules(
            EntitiesModule(
                DbShipmentDocument::class,
                DbShipmentDocumentBatch::class,
            ),
            DatabaseSelectorModule(),
            CrdbDefaultCustomAliasModule,
        )
        .build()

    // This test runs on MySQL, so the custom CRDB transactor is aliased to the default one.
    private object CrdbDefaultCustomAliasModule : KAbstractModule() {
        override fun configure() {
            bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
        }
    }

    @Inject
    private lateinit var shipmentDocumentCreateJobHandler: ShipmentDocumentCreateJobHandler

    @Inject
    private lateinit var dbShipmentDocumentBatchFactory: DbShipmentDocumentBatch.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `creates a shipment document for the published create job`() {
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val dbShipmentDocumentBatch = transactor.callPrimary { session ->
            dbShipmentDocumentBatchFactory.create(session, brandOrderToken)
        }

        val jobRun = shipmentDocumentCreateJobHandler.handle(
            ShipmentDocumentCreateJob(
                shipmentDocumentBatchToken = dbShipmentDocumentBatch.token,
                type = ShipmentDocument.Type.TYPE_UNKNOWN,
                fileName = FILE_NAME,
                filePath = FILE_PATH,
                fileExtension = ShipmentDocument.Extension.PDF,
            ),
        )
        assertThat(jobRun.succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocument = ShipmentDocumentQueries.findByBatchToken(
                session = session,
                shipmentDocumentBatchToken = dbShipmentDocumentBatch.token,
                isDeleted = false,
            ).single()
            with(dbShipmentDocument) {
                assertThat(shipmentDocumentBatch.token).isEqualTo(dbShipmentDocumentBatch.token)
                assertThat(type).isEqualTo(ShipmentDocument.Type.TYPE_UNKNOWN)
                assertThat(fileName).isEqualTo(FILE_NAME)
                assertThat(filePath).isEqualTo(FILE_PATH)
                assertThat(fileExtension).isEqualTo(ShipmentDocument.Extension.PDF)
            }
        }
    }
}
