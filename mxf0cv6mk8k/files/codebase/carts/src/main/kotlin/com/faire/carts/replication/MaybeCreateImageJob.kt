package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbImage
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.persistence.DbProductTable
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Image
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnQueryOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@YawnProjection
internal data class ProductImageReference(
    val imageToken: Token<IMAGE>,
    val productToken: Token<PRODUCT>,
)

@YawnProjection
internal data class ProductOptionImageReference(
    val imageToken: Token<IMAGE>,
    val productOptionToken: Token<PRODUCT_OPTION>,
)

internal data class MaybeCreateImageJob(
    val images: List<Image>,
    val skipProductTokens: Set<Token<PRODUCT>> = setOf(),
    val skipProductOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(),
) : MqJob

private const val BATCH_SIZE = 1000
private const val MAX_TOKENS_PER_UPDATE_JOB = 100

/**
 * We're experiencing contention in ProductOptionEvent consumption due to image creation,
 * so we're trying to see if deferring image creation to an async job helps
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class MaybeCreateImageJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : JobHandler<MaybeCreateImageJob> {
    override fun handle(job: MaybeCreateImageJob): JobRun {
        transactor.callPrimary { session ->
            DbImage.Factory.maybeCreate(session, job.images)
        }

        // Update any products and options that reference the updated images.
        val images = job.images.associateBy { it.token!! }

        transactor.callReplicaReadOnly { session ->
            // (1) Find all products and product-options associated with any of the image tokens.
            val resultsByImageToken = images.keys
                .asSequence()
                .map { it.toToken<IMAGE>() }
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnProjectedCriteria(DbProductTable) { products ->
                        val imageTokens = addIsNotNull(products.bestImageToken)
                        addIn(imageTokens, chunk)
                        project(
                            ProductImageReferenceProjection.create(
                                imageToken = imageTokens,
                                productToken = products.token,
                            ),
                        )
                    }.listBatched(
                        batchSize = BATCH_SIZE,
                        orders = listOf { YawnQueryOrder.asc(token) },
                    )
                        .map { result ->
                            ProductAndImageToken(
                                imageToken = result.imageToken,
                                productToken = result.productToken,
                            )
                        } +

                        session.createYawnProjectedCriteria(DbProductOptionTable) { productOptions ->
                            val imageTokens = addIsNotNull(productOptions.bestImageToken)
                            addIn(imageTokens, chunk)
                            project(
                                ProductOptionImageReferenceProjection.create(
                                    imageToken = imageTokens,
                                    productOptionToken = productOptions.token,
                                ),
                            )
                        }.listBatched(
                            batchSize = BATCH_SIZE,
                            orders = listOf { YawnQueryOrder.asc(token) },
                        )
                            .map { result ->
                                ProductAndImageToken(
                                    imageToken = result.imageToken,
                                    productOptionToken = result.productOptionToken,
                                )
                            }
                }
                .filterNot { it.productToken in job.skipProductTokens }
                .filterNot { it.productOptionToken in job.skipProductOptionTokens }
                .groupBy { it.imageToken }

            // (2) For each image, create jobs to update the flattened entities.
            val jobsToPublish = resultsByImageToken
                .flatMap { (imageToken, results) ->
                    results.chunked(MAX_TOKENS_PER_UPDATE_JOB).map { chunk ->
                        val productTokens = chunk.mapNotNull { it.productToken }
                        val productOptionTokens = chunk.mapNotNull { it.productOptionToken }
                        UpdateImageDetailsJob(
                            updatedImage = images.getValue(imageToken.id),
                            productTokens = productTokens,
                            productOptionTokens = productOptionTokens,
                        )
                    }
                }

            jobPublisher.publishInBatch(jobsToPublish)
        }

        return JobRun.done()
    }

    data class ProductAndImageToken(
        val imageToken: Token<IMAGE>,
        val productToken: Token<PRODUCT>? = null,
        val productOptionToken: Token<PRODUCT_OPTION>? = null,
    )
}
