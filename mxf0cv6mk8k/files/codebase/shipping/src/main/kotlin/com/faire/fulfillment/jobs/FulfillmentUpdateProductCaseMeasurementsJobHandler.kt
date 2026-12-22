package com.faire.fulfillment.jobs

import com.faire.api.ApiException
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.shipping.fulfillment.jobs.FulfillmentUpdateProductCaseMeasurementsJob
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver.Companion.CASE_MEASUREMENTS_SYNC_CONFIG_TYPES
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.eclipse.jetty.http.HttpStatus

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentUpdateProductCaseMeasurementsJobHandler @Inject internal constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
    private val shipbobSyncSettingsResolver: ShipbobSyncSettingsResolver,
) : JobHandler<FulfillmentUpdateProductCaseMeasurementsJob> {

    override fun handle(job: FulfillmentUpdateProductCaseMeasurementsJob): JobRun {
        if (!shipbobSyncSettingsResolver.isSyncEnabled(job.brandToken, CASE_MEASUREMENTS_SYNC_CONFIG_TYPES)) {
            return JobRun.skip("MEASUREMENTS_SYNC or PRODUCT_SYNC not enabled for brand ${job.brandToken.id}")
        }
        try {
            catalogsServiceClient.updateProduct(
                UpdateProductRequest(
                    product = BrandProductUpdate(
                        brandToken = job.brandToken.id,
                        token = job.productToken.id,
                        options = job.updates.map { update ->
                            BrandProductOptionUpdate(
                                token = update.productOptionToken.id,
                                caseMeasurements = update.caseMeasurements,
                                updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                                    .add(BrandProductOptionUpdate::caseMeasurements)
                                    .build(),
                            )
                        },
                        updateMask = FieldMaskBuilder<BrandProductUpdate>()
                            .add(BrandProductUpdate::options)
                            .build(),
                    ),
                    source = ProductCreationSource(
                        createdWith = Product.CreatedWith.FULFILLED_BY_FAIRE,
                    ),
                ),
            )
        } catch (e: ApiException) {
            if (!HttpStatus.isClientError(e.statusCode) || e.statusCode == HttpStatus.TOO_MANY_REQUESTS_429) throw e
            return JobRun.abort("Catalogs rejected case measurements for product ${job.productToken.id}", e)
        }
        return JobRun.done()
    }
}
