package com.faire.product

import com.faire.address.Country
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class FetchVariationMapLocalizedDataJob(
    val productToken: Token<PRODUCT>,
    val productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    val variationMapVersion: Long?,
) : MqJob

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
@TagProductArea(ProductArea.CATALOGS_MIGRATION)
internal class FetchVariationMapLocalizedDataJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val env: Env,
    private val catalogsServiceClient: CatalogsServiceClient,
) : JobHandler<FetchVariationMapLocalizedDataJob> {
    override fun handle(job: FetchVariationMapLocalizedDataJob): JobRun {
        if (job.variationMapVersion != null) {
            val currentVersion = transactor.callPrimaryReadOnly { session ->
                job.productOptionTokens
                    .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                    .firstNotNullOfOrNull { chunk ->
                        session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                            addIn(fields.cid.productOptionToken, chunk)
                        }
                            .first()
                            ?.sourceVersion
                    }
            }
            if (currentVersion == null) {
                // All localized variation rows for this product's options have been removed
                // between event consumption and job execution (e.g., product/options deleted,
                // or all locales removed by a later sync). There is nothing to update.
                return JobRun.skip("No localized variation fields exist for ${job.productToken}")
            }
            if (job.variationMapVersion != currentVersion) {
                return JobRun.skip("Replicated product option map for ${job.productToken} has been updated")
            }
        }

        if (env.isStagingOrPrerelease) {
            logger.info(
                "Carts FetchVariationMapLocalizedDataJob fetching localized fields for ${job.productToken}\n" +
                    "with product option tokens ${job.productOptionTokens}\n" +
                    "in version ${job.variationMapVersion}",
            )
        }

        val result = try {
            catalogsServiceClient.getProductOptionsLocalizedData(
                request = InternalGetProductOptionsLocalizedDataRequest(
                    productToken = job.productToken.id,
                    productOptionTokens = job.productOptionTokens.map { it.id },
                    version = job.variationMapVersion,
                ),
            )
        } catch (ex: Exception) {
            return JobRun.retry("Unable to get localized data from FetchVariationMapLocalizedDataJobHandler ${ex.message}", ex)
        }

        if (job.variationMapVersion != null && job.variationMapVersion != result.version) {
            return JobRun.skip("Source product option variation map for ${job.productToken} has been updated")
        }

        if (env.isStagingOrPrerelease) {
            logger.info("Carts FetchVariationMapLocalizedDataJob updating ${result.productOptionLocalizedData}")
        }

        transactor.callPrimary { session ->
            val productOptionsWithExistingRows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addIn(fields.cid.productOptionToken, job.productOptionTokens)
            }
                .list()
                .map { it.productOption }
                .distinctBy { it.token }

            for (productOption in productOptionsWithExistingRows) {
                val response = result.productOptionLocalizedData[productOption.token.id] ?: continue
                productOption.syncLocalizedVariationFields(session, convertToVariationFields(response))
            }
        }

        return JobRun.done()
    }

    private fun convertToVariationFields(
        productOptionLocalizedData: ProductOptionLocalizedData,
    ): Map<LocaleKey, VariationFields> {
        return productOptionLocalizedData.variationFields.associate { entry ->
            val localeKey = LocaleKey(
                country = entry.localeKey!!.country?.let { Country.fromIsoCode(it) },
                language = entry.localeKey!!.language!!,
            )
            val variationFields = VariationFields(
                styleName = entry.variationFields!!.styleName!!,
                styleGroupName = entry.variationFields!!.styleGroupName!!,
            )
            localeKey to variationFields
        }
    }
}
