package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.email.EmailRecipientData
import com.faire.email.EmailTemplate
import com.faire.email.OutgoingEmailSender
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.retailers.internal_service.BrandCatalogImportFailed
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.persistence.DbApiFailure
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportOutcomeRecorder @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val outgoingEmailSender: OutgoingEmailSender,
    private val dbApiFailureFactory: DbApiFailure.Factory,
) {
    fun markFailed(
        importId: Id<DbBrandCatalogImport>,
        apiFailure: ApiFailure,
        failurePoint: FailurePoint,
        inFailureTransaction: (WriteSession) -> Unit = {},
    ) {
        // Note: Send failure email first to avoid a race condition between marking it as failed and retry triggering.
        val (userToken, brandCatalogImportFailedData) = transactor.callPrimaryReadOnly { session ->
            val dbImport = session.load(importId)

            Pair(
                dbImport.user_token,
                BrandCatalogImportFailed(
                    totalProductsCount = dbImport.total_products_count,
                    importedProductsCount = dbImport.imported_products_count,
                    failurePoint = failurePoint,
                ),
            )
        }

        val failedAt = clock.currentTimeSeconds()
        outgoingEmailSender.sendNow(
            template = EmailTemplate.BRAND_CATALOG_IMPORT_FAILURE_NOTIFICATION,
            toUser = userToken,
            data = brandCatalogImportFailedData,
            idempotenceToken = "$importId:${EmailTemplate.BRAND_CATALOG_IMPORT_FAILURE_NOTIFICATION}:$failedAt",
            intendedRecipients = setOf(
                EmailRecipientData(userToken = userToken, type = EmailRecipientData.Type.TO),
            ),
        )

        transactor.callPrimary { session ->
            val dbImport = session.load(importId)
            dbImport.markFailed(dbApiFailureFactory.create(apiFailure))
            session.save(dbImport)
            inFailureTransaction(session)
        }
    }
}
