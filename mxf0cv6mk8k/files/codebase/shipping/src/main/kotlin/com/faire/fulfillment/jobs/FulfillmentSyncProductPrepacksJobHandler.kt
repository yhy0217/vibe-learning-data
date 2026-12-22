package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncProductPrepacksJob
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.ExistingPrepackMatch
import com.faire.shipping.fulfillment.service.FulfillmentPrepackSyncReconciler
import com.faire.shipping.fulfillment.service.FulfillmentSyncOptionStateFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.PrepackValidationResult
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.fulfillment.service.ValidatedLivePrepack
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)
private val slowLogger = SlowLogger(logger)
private val LOCK_RETRY_DURATION: Duration = Duration.ofSeconds(2)
private val PREPACK_SYNC_LOCK_DURATION: Duration = Duration.ofSeconds(60)
private val REQUIRED_SYNC_CONFIGS: List<FulfillmentConfigType> = listOf(
    FulfillmentConfigType.PRODUCT_SYNC,
    FulfillmentConfigType.PREPACK_SYNC,
)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncProductPrepacksJobHandler @Inject constructor(
    private val globalLock: GlobalLock,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val fulfillmentSyncOptionStateFetcher: FulfillmentSyncOptionStateFetcher,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val clock: Clock,
    private val randoms: Randoms,
) : JobHandler<FulfillmentSyncProductPrepacksJob> {
    override fun handle(job: FulfillmentSyncProductPrepacksJob): JobRun {
        val disabledConfig = findDisabledSyncConfig(job.brandToken)
        if (disabledConfig != null) {
            return JobRun.skip("$disabledConfig not enabled for brand ${job.brandToken.id}")
        }

        val lockResult = try {
            globalLock.tryRunWithLock(
                lockName = FulfillmentCreateOrUpdateProductJobHandler.productSyncLockName(job.productToken),
                lockDurationMillis = PREPACK_SYNC_LOCK_DURATION.toMillis(),
            ) {
                syncProductPrepacks(
                    brandToken = job.brandToken,
                    productToken = job.productToken,
                )
            }
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }

        return when (lockResult) {
            is GlobalLock.RunResult.Executed -> JobRun.done()
            is GlobalLock.RunResult.CouldNotLock -> JobRun.tryLater(
                message = "Product sync lock is currently held for ${job.productToken}",
                duration = LOCK_RETRY_DURATION,
            )
        }
    }

    private fun findDisabledSyncConfig(brandToken: Token<BRAND>): FulfillmentConfigType? {
        return REQUIRED_SYNC_CONFIGS.firstOrNull { configType ->
            !fulfillmentSyncSettingsService.isConfigEnabled(
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = configType,
            )
        }
    }

    private fun syncProductPrepacks(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ) {
        val product = fetchProduct(brandToken, productToken) ?: return
        val eligiblePrepacks = fetchEligiblePrepacks(brandToken, productToken)

        val overlappingOptionTokens = FulfillmentPrepackSyncReconciler.findOverlappingOptionTokens(eligiblePrepacks)
        if (overlappingOptionTokens.isNotEmpty()) {
            slowLogger.warn(
                key = "prepack-sync-overlapping-options",
                messageSupplier = {
                    "Skipping prepack sync - product has overlapping options across multiple eligible prepacks"
                },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "brandToken" to brandToken.id,
                        "productToken" to productToken.id,
                        "overlappingOptionTokens" to overlappingOptionTokens.map { it.id },
                    )
                },
            )
            return
        }

        val validationResult = if (eligiblePrepacks.isEmpty()) {
            PrepackValidationResult(validPrepacks = listOf(), invalidPrepackTokens = listOf())
        } else {
            validatePrepacks(brandToken, productToken, product, eligiblePrepacks)
        }

        val prepacksToCreate = reconcileMatches(
            productToken = productToken,
            validPrepacks = validationResult.validPrepacks,
            preservedRecipes = validationResult.invalidPrepackRecipes,
        )
        if (prepacksToCreate.isEmpty()) {
            return
        }

        createPrepacksInVendor(brandToken, productToken, product, prepacksToCreate)
    }

    private fun fetchProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): Product? {
        return catalogsServiceClient.listProducts(
            ListProductsRequest(
                brandToken = brandToken.id,
                productTokens = listOf(productToken.id),
            ),
        ).products.singleOrNull()
    }

    private fun fetchEligiblePrepacks(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): List<ProductCollection> {
        val prepacks = catalogsServiceClient.getPrepacks(
            GetPrepacksRequest(
                brandToken = brandToken.id,
                productToken = productToken.id,
            ),
        ).prepacks
        return FulfillmentPrepackSyncReconciler.filterEligiblePrepacks(prepacks)
    }

    private fun validatePrepacks(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        product: Product,
        eligiblePrepacks: List<ProductCollection>,
    ): PrepackValidationResult {
        val optionTokens = eligiblePrepacks
            .flatMap { prepack -> prepack.items }
            .mapNotNullToSet { it.productOptionToken?.toToken<PRODUCT_OPTION>() }
        val strategiesByOptionToken = fulfillmentSyncOptionStateFetcher.fetchFulfillmentStrategies(optionTokens)

        val validationResult = FulfillmentPrepackSyncReconciler.validateLivePrepacks(
            product = product,
            eligiblePrepacks = eligiblePrepacks,
            strategiesByOptionToken = strategiesByOptionToken,
        )
        if (validationResult.invalidPrepackTokens.isNotEmpty()) {
            slowLogger.warn(
                key = "prepack-sync-invalid-prepacks",
                messageSupplier = { "Skipping invalid or mixed-strategy prepacks during prepack sync" },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "brandToken" to brandToken.id,
                        "productToken" to productToken.id,
                        "invalidPrepackTokens" to validationResult.invalidPrepackTokens,
                    )
                },
            )
        }
        return validationResult
    }

    private fun reconcileMatches(
        productToken: Token<PRODUCT>,
        validPrepacks: List<ValidatedLivePrepack>,
        preservedRecipes: Set<PrepackRecipe>,
    ): List<ValidatedLivePrepack> {
        return transactor.callPrimary { session ->
            val dbExistingMatches = FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(productToken),
                includeDeleted = true,
            )
            val plan = FulfillmentPrepackSyncReconciler.reconcile(
                livePrepacks = validPrepacks,
                existingMatches = dbExistingMatches.map { dbMatch ->
                    ExistingPrepackMatch(
                        token = dbMatch.token,
                        productOptionToken = dbMatch.productOptionToken,
                        prepackRecipe = dbMatch.prepackRecipe,
                        lastSyncedAt = dbMatch.lastSyncedAt,
                        isDeleted = dbMatch.isDeleted,
                    )
                },
                preservedRecipes = preservedRecipes,
            )
            val dbMatchesByToken = dbExistingMatches.associateBy { it.token }
            val now = clock.currentDateTime()
            for (token in plan.toRestoreTokens) {
                val dbMatch = dbMatchesByToken.getValue(token)
                dbMatch.restorePrepack(now)
                session.update(dbMatch)
            }
            for (token in plan.toSoftDeleteTokens) {
                val dbMatch = dbMatchesByToken.getValue(token)
                dbMatch.softDeletePrepack()
                session.update(dbMatch)
            }
            plan.toCreate
        }
    }

    private fun createPrepacksInVendor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        product: Product,
        prepacksToCreate: List<ValidatedLivePrepack>,
    ) {
        val authorization = fulfillmentVendorClient.resolveAuthorization(brandToken)

        for (prepack in prepacksToCreate) {
            val request = FulfillmentPrepackSyncReconciler.buildCreateRequest(
                vendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>(),
                productToken = productToken,
                product = product,
                livePrepack = prepack,
            )
            fulfillmentVendorClient.createVendorPrepackProduct(
                brandToken = brandToken,
                prepack = request,
                authorization = authorization,
            )
        }
    }
}
