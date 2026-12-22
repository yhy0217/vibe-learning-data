package com.faire.catalogs.products.taxonomy_predictor

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_BOOK_ADULT_LLM_FALLBACK_BACKFILL_261016
import com.faire.catalogs.products.taxonomy_predictor.jobs.BookAdultLlmFallbackJob
import com.faire.catalogs.products.taxonomy_predictor.service.ProductTaxonomyTypeUpdater
import com.faire.common.Descriptions
import com.faire.common.nullIfEmpty
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import com.faire.proto.data.Product
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val FLARE_RETRY_DELAY = Duration.ofMinutes(5)

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
class BookAdultLlmFallbackJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val wireAdapter: WireAdapter,
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
    private val productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater,
    private val settings: Settings,
) : JobHandler<BookAdultLlmFallbackJob> {
    override fun handle(job: BookAdultLlmFallbackJob): JobRun {
        if (!settings.get(ENABLE_BOOK_ADULT_LLM_FALLBACK_BACKFILL_261016)) {
            return JobRun.skip("Book-Adult LLM fallback backfill is disabled")
        }

        val product = transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, job.productToken)
            if (!isStillInCohort(session, dbProduct, job)) {
                return@callPrimaryReadOnly null
            }

            val dynamoFields = dynamoLocalizedFieldFetcher.fetchLocalizedFieldsByPropertyFromDynamo(
                entities = listOf(dbProduct),
                sourceProperties = setOf(DbCatalogProduct::name, DbCatalogProduct::description),
                localeKey = LocaleKey.ENGLISH,
            ).values.singleOrNull().orEmpty()
            val image = dbProduct.getWiredBestImage(wireAdapter)
            TaxonomyTypePredictionProduct(
                token = dbProduct.token,
                name = dynamoFields[DbCatalogProduct::name]?.nullIfEmpty()
                    ?: dbProduct.getNameForLocale(LocaleKey.ENGLISH),
                description = dynamoFields[DbCatalogProduct::description]?.nullIfEmpty()
                    ?.let { Descriptions.truncate(it, Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH) }
                    ?: dbProduct.getDescriptionForLocale(LocaleKey.ENGLISH),
                taxonomyType = dbProduct.taxonomyType?.let { wireAdapter.toWire(it) },
                brandToken = dbProduct.brandToken,
                hasUserDefinedTaxonomyType = dbProduct.taxonomyTypeToken != null,
                imageUrl = image?.url,
            )
        } ?: return JobRun.skip("Product is no longer in the Book-Adult backfill cohort")

        val result = productTaxonomyTypeUpdater.applyBooksLlmFallback(product, job.expectedTaxonomyTypeToken)
        if (result.retry) {
            return JobRun.tryLater("FLARE did not respond for ${job.productToken}", duration = FLARE_RETRY_DELAY)
        }
        return JobRun.done()
    }

    private fun isStillInCohort(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        job: BookAdultLlmFallbackJob,
    ): Boolean {
        if (dbProduct.taxonomyTypeToken != job.expectedTaxonomyTypeToken) {
            return false
        }
        if (dbProduct.states.lifecycleState != Product.LifecycleState.PUBLISHED) {
            return false
        }
        if (!job.purchasableOnly) {
            return true
        }
        return dbProduct.states.state == Product.State.FOR_SALE && dbProduct.brand.active
    }
}
