package com.faire.carts.replication

import com.faire.carts.persistence.DbProductFlattenedTable
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class UpdateImageDetailsJob(
    val updatedImage: Image,
    val productTokens: List<Token<PRODUCT>>,
    val productOptionTokens: List<Token<PRODUCT_OPTION>>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.CART)
internal class UpdateImageDetailsJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<UpdateImageDetailsJob> {
    override fun handle(job: UpdateImageDetailsJob): JobRun {
        transactor.callPrimary { session ->
            val dbFlattenedProducts = session.createYawnCriteria(DbProductFlattenedTable) { product ->
                addIn(product.token, job.productTokens)
            }
                .list()

            for (dbFlattenedProduct in dbFlattenedProducts) {
                if (dbFlattenedProduct.cartProductFlattened.bestImage?.token != job.updatedImage.token) {
                    continue
                }

                dbFlattenedProduct.cartProductFlattened = dbFlattenedProduct.cartProductFlattened.copy(
                    bestImage = job.updatedImage,
                )
            }

            val dbFlattenedOptions = session.createYawnCriteria(DbProductOptionFlattenedTable) { productOption ->
                addIn(productOption.token, job.productOptionTokens)
            }
                .list()

            for (dbFlattenedOption in dbFlattenedOptions) {
                if (dbFlattenedOption.cartProductOptionFlattened?.bestImage?.token != job.updatedImage.token) {
                    continue
                }

                dbFlattenedOption.cartProductOptionFlattened = dbFlattenedOption.cartProductOptionFlattened!!.copy(
                    bestImage = job.updatedImage,
                )
            }
        }

        return JobRun.done()
    }
}
