package com.faire.catalogs.product_option_3d_models.service

import com.faire.catalogs.product_option_3d_models.jobs.GenerateProductOption3dModelJob
import com.faire.catalogs.product_option_3d_models.persistence.entities.DbProductOption3dModel
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelSource
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelState
import com.faire.catalogs.product_option_3d_models.persistence.queries.ProductOption3dModelQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.catalogs.ProductOption3dModel
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dModelGenerator @Inject internal constructor(
    private val transactor: Transactor,
    private val writeAccess: ProductOption3dModelWriteAccess,
    private val factory: DbProductOption3dModel.Factory,
    private val tripoMultiviewClient: TripoMultiviewClient,
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
    private val protoAdapter: ProductOption3dModelProtoAdapter,
) {
    fun generate(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        views: ValidatedGenerateProductOption3dViews,
    ): ProductOption3dModel {
        val optionIdentity = writeAccess.requireWritableOption(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
        )

        val tripoTaskId = try {
            tripoMultiviewClient.createMultiviewTask(views)
        } catch (throwable: Exception) {
            logger.warn(
                throwable,
                "Failed to start Tripo 3D generation",
                CustomLogDetails.metadata("productOptionToken" to productOptionToken),
            )
            return persistErrorIfUnoccupied(optionIdentity, productOptionToken)
        }

        val created = transactor.callPrimary { session ->
            val dbReplaced = writeAccess.softDeleteExisting(session, productOptionToken)
            val dbProductOption3dModel = factory.create(
                session = session,
                brandToken = optionIdentity.brandToken,
                productToken = optionIdentity.productToken,
                productOptionToken = productOptionToken,
                state = ProductOption3dModelState.GENERATING,
                source = ProductOption3dModelSource.GENERATED_FROM_IMAGES,
            )
            CreatedModel(
                token = dbProductOption3dModel.token,
                proto = protoAdapter.toProto(session, dbProductOption3dModel),
                replacedToken = dbReplaced?.token,
            )
        }

        try {
            jobPublisher.publish(
                GenerateProductOption3dModelJob(
                    modelToken = created.token,
                    tripoTaskId = tripoTaskId,
                    startedAtMillis = clock.currentTimeMillis(),
                ),
            )
            return created.proto
        } catch (throwable: Exception) {
            logger.warn(
                throwable,
                "Failed to publish 3D generation job",
                CustomLogDetails.metadata("productOption3dModelToken" to created.token),
            )
            return restorePreviousOrMarkError(created)
        }
    }

    private fun persistErrorIfUnoccupied(
        optionIdentity: ProductOptionIdentity,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): ProductOption3dModel {
        return transactor.callPrimary { session ->
            val dbExisting = ProductOption3dModelQueries.singleOrNullByProductOptionTokenForUpdate(
                session = session,
                productOptionToken = productOptionToken,
            )
            if (dbExisting != null) {
                protoAdapter.toProto(session, dbExisting)
            } else {
                val dbProductOption3dModel = factory.create(
                    session = session,
                    brandToken = optionIdentity.brandToken,
                    productToken = optionIdentity.productToken,
                    productOptionToken = productOptionToken,
                    state = ProductOption3dModelState.ERROR,
                    source = ProductOption3dModelSource.GENERATED_FROM_IMAGES,
                )
                protoAdapter.toProto(session, dbProductOption3dModel)
            }
        }
    }

    private fun restorePreviousOrMarkError(created: CreatedModel): ProductOption3dModel {
        return transactor.callPrimary { session ->
            val dbProductOption3dModel = session.load(DbProductOption3dModel::class, created.token)
            dbProductOption3dModel.markError(session)
            val dbReplaced = created.replacedToken?.let { session.load(DbProductOption3dModel::class, it) }
            if (dbReplaced == null || dbReplaced.state != ProductOption3dModelState.PUBLISHED) {
                protoAdapter.toProto(session, dbProductOption3dModel)
            } else {
                dbProductOption3dModel.softDelete(session)
                val dbRestored = factory.create(
                    session = session,
                    brandToken = dbReplaced.brandToken,
                    productToken = dbReplaced.productToken,
                    productOptionToken = dbReplaced.productOptionToken,
                    state = ProductOption3dModelState.PUBLISHED,
                    source = dbReplaced.source,
                    glbS3Key = dbReplaced.glbS3Key,
                    glbCdnUrl = dbReplaced.glbCdnUrl,
                )
                protoAdapter.toProto(session, dbRestored)
            }
        }
    }

    private data class CreatedModel(
        val token: Token<PRODUCT_OPTION_3D_MODEL>,
        val proto: ProductOption3dModel,
        val replacedToken: Token<PRODUCT_OPTION_3D_MODEL>?,
    )
}
