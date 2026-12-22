// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.NotFoundException
import com.faire.api.common.toValidatedRequiredToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.brand.BasicBrandViewQueries
import com.faire.brand.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_DELISTING_REPORTING_PARTY
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED_DMCA
import com.faire.email.OutgoingEmailSender
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.OwningBrandCache
import com.faire.product.ProductQueries
import com.faire.product.delisting.ProductDelistingSetting.BULK_PRODUCT_DELISTING_MAX_BATCH_SIZE_082322
import com.faire.product.safety.DbBackendAdminDelistedProduct
import com.faire.product.safety.DbBackendAdminProductDelistingReportingParty
import com.faire.proto.admin.AdminComment
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.product_delisting.ProductWithDelistingMetadata
import com.faire.proto.product_delisting.ReportingParty
import com.faire.retailers.admin.DbAdminComment
import com.faire.settings.Settings
import com.faire.users.BasicUserQueries
import com.faire.users.UserQueries
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PaginationResult
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.format.ISODateTimeFormat

private val logger = Logger.getLogger(ProductArea.PRODUCT_DELISTING)

/**
 * Provides functionality for Admins to delist products for provided reasons.
 */
@Singleton
class ProductDelistingService @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val emailSender: OutgoingEmailSender,
    private val owningBrandCache: OwningBrandCache,
    private val dbAdminDelistedProductFactory: DbBackendAdminDelistedProduct.Factory,
    private val dbAdminReportingPartyFactory: DbBackendAdminProductDelistingReportingParty.Factory,
    private val wireAdapter: WireAdapter,
) {
    fun bulkDelistProducts(
        productTokens: Set<Token<PRODUCT>>,
        brandToken: Token<BRAND>,
        delistingUserToken: Token<USER>,
        delistReason: DelistedProduct.Reason,
        comment: String?,
        shouldValidateBatchSize: Boolean,
        partialReportingParty: ReportingParty?,
        shouldValidateNotDelisted: Boolean,
    ) {
        if (shouldValidateBatchSize) {
            validateBatchSize(productTokens, "delist")
        }
        requireProductsBelongToBrand(productTokens, brandToken)
        if (shouldValidateNotDelisted) {
            requireProductsNotDelisted(productTokens)
        }

        val reportingParty = partialReportingParty?.let { getOrCreateReportingParty(partialReportingParty) }

        logger.info(
            message = "Delisting products",
            metadata = mutableMapOf(
                "brandToken" to brandToken,
                "numberOfProductTokens" to productTokens.size,
            ),
        )

        val (delistCount, notFoundProductTokens) = bulkActionOnProducts(productTokens) { productToken ->
            delistProduct(productToken, delistReason, delistingUserToken, comment, reportingParty)
        }

        if (notFoundProductTokens.size < productTokens.size) {
            sendProductsDelistedEmail(
                brandToken = brandToken,
                delistReason = delistReason,
                delistedProductTokens = productTokens - notFoundProductTokens.mapToSet { it.toToken<PRODUCT>() },
                reportingPartyName = reportingParty?.name,
            )

            if (delistCount > 0) {
                createAdminComment(
                    brandToken = brandToken,
                    userToken = delistingUserToken,
                    comment = comment ?: DEFAULT_DELIST_COMMENT,
                    reason = AdminComment.Reason.BRAND_PRODUCTS_DELISTED,
                    actionDescription = "$delistCount product${if (delistCount > 1) "s" else ""} delisted",
                )
            }
        }

        if (notFoundProductTokens.isNotEmpty()) {
            throw notFound(
                entityTokens = notFoundProductTokens.map { it.toToken<PRODUCT>() },
                message = "Failed to delist some products.",
            )
        }
    }

    fun bulkRelistProducts(
        productTokens: Set<Token<PRODUCT>>,
        brandToken: Token<BRAND>,
        relistingUserToken: Token<USER>,
        comment: String?,
        shouldValidateBatchSize: Boolean,
    ) {
        if (shouldValidateBatchSize) {
            validateBatchSize(productTokens, "relist")
        }
        requireProductsBelongToBrand(productTokens, brandToken)

        logger.info(
            message = "Relisting products",
            metadata = mutableMapOf(
                "brandToken" to brandToken,
                "numberOfProductTokens" to productTokens.size,
            ),
        )

        val (relistCount, notFoundProductTokens) = bulkActionOnProducts(productTokens) { productToken ->
            relistProduct(productToken, relistingUserToken, comment)
        }

        if (notFoundProductTokens.size < productTokens.size) {
            if (relistCount > 0) {
                createAdminComment(
                    brandToken = brandToken,
                    userToken = relistingUserToken,
                    comment = comment ?: DEFAULT_RELIST_COMMENT,
                    reason = AdminComment.Reason.BRAND_PRODUCTS_RELISTED,
                    actionDescription = "$relistCount product${if (relistCount > 1) "s" else ""} relisted",
                )
            }
        }

        if (notFoundProductTokens.isNotEmpty()) {
            throw notFound(
                entityTokens = notFoundProductTokens.map { it.toToken<PRODUCT>() },
                message = "Failed to relist some products.",
            )
        }
    }

    private inline fun bulkActionOnProducts(
        productTokens: Set<Token<PRODUCT>>,
        singleProductAction: (Token<PRODUCT>) -> Boolean,
    ): Pair<Int, List<String>> {
        var successCount = 0
        val notFoundProductTokens = mutableListOf<String>()
        for (productToken in productTokens) {
            try {
                val success = singleProductAction(productToken)
                if (success) successCount += 1
            } catch (ex: NotFoundException) {
                notFoundProductTokens.add(productToken.id)
            }
        }
        return Pair(successCount, notFoundProductTokens)
    }

    private fun delistProduct(
        productToken: Token<PRODUCT>,
        delistReason: DelistedProduct.Reason,
        delistingUserToken: Token<USER>,
        comment: String?,
        reportingParty: ReportingParty?,
    ): Boolean {
        return transactor.callPrimary { session ->
            // Check early to ensure the product is valid.
            owningBrandCache.getOwningBrand(productToken)

            if (isProductDelisted(session, productToken)) {
                logger.warn("Product $productToken is already delisted.")
                return@callPrimary false
            }

            createDelistedProduct(
                session = session,
                productToken = productToken,
                delistReason = delistReason,
                delistComment = comment,
                delistedByUserToken = delistingUserToken,
                reportingPartyToken = reportingParty?.token?.toToken(),
            )

            return@callPrimary true
        }
    }

    private fun relistProduct(
        productToken: Token<PRODUCT>,
        relistingUserToken: Token<USER>,
        comment: String?,
    ): Boolean {
        return transactor.callPrimary { session ->
            // Check early to ensure the product is valid.
            owningBrandCache.getOwningBrand(productToken)

            val dbAdminDelistedProduct = findLatestDelistedByProductToken(
                session = session,
                productToken = productToken,
            )
            if (dbAdminDelistedProduct == null || dbAdminDelistedProduct.relistedAt != null) {
                logger.warn("Product $productToken is not currently delisted. Cannot relist this product.")
                return@callPrimary false
            }

            dbAdminDelistedProduct.relistProduct(
                session = session,
                relistedAt = clock.currentDateTime(),
                relistedByUserToken = relistingUserToken,
                relistComment = comment,
            )

            return@callPrimary true
        }
    }

    fun getDelistedProductsForBrand(
        brandToken: Token<BRAND>,
        pageNumber: Long,
        pageSize: Long,
    ): QueryResultWithTotalCount<ProductWithDelistingMetadata> {
        return transactor.callReplicaReadOnly { session ->
            AdminDelistedProductQueries.findPaginatedDelistedProductsForBrand(
                session = session,
                brandToken = brandToken,
                pageNumber = pageNumber.toInt(),
                pageSize = pageSize.toInt(),
            ).mapResults { wireAdapter.toWire(it) }
        }
    }

    fun getDelistedProductsCountForBrand(brandToken: Token<BRAND>): Int {
        return transactor.callReplicaReadOnly { session ->
            AdminDelistedProductQueries.findDelistedProductCountByBrandToken(session, brandToken)
        }
    }

    fun findReportingPartiesByPartialName(
        partialName: String,
        page: Page,
    ): PaginationResult<ReportingParty> {
        return transactor.callReplicaReadOnly { session ->
            ReportingPartyQueries.findReportingPartiesByPartialName(session, partialName, page)
                .map { wireAdapter.toWire(it) }
        }
    }

    private fun createDelistedProduct(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        delistReason: DelistedProduct.Reason,
        delistComment: String?,
        delistedByUserToken: Token<USER>,
        reportingPartyToken: Token<PRODUCT_DELISTING_REPORTING_PARTY>?,
    ): DbBackendAdminDelistedProduct {
        val dbProduct = ProductQueries.findByToken(session, productToken)
        val dbBrand = BasicBrandViewQueries.findByToken(session, dbProduct.brandToken)
        val dbUser = BasicUserQueries.findByToken(session, delistedByUserToken)
        return dbAdminDelistedProductFactory.create(
            session = session,
            product = dbProduct,
            brand = dbBrand,
            delistReason = delistReason,
            delistComment = delistComment,
            delistedByUser = dbUser,
            reportingPartyToken = reportingPartyToken,
        )
    }

    private fun isProductDelisted(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return AdminDelistedProductQueries.isProductDelisted(session, productToken)
    }

    private fun findLatestDelistedByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbBackendAdminDelistedProduct? {
        return AdminDelistedProductQueries.findLatestByProductToken(
            session = session,
            productToken = productToken,
        )
    }

    private fun getProductsNotBelongingToBrand(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            ProductQueries.getProductTokensNotOwnedByBrand(session, brandToken, productTokens)
        }
    }

    private fun getDelistedProductsByProductTokens(productTokens: Set<Token<PRODUCT>>): Set<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            AdminDelistedProductQueries.findDelistedProductsByProductTokens(session, productTokens)
        }
    }

    private fun createAdminComment(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        comment: String,
        reason: AdminComment.Reason,
        actionDescription: String,
    ) {
        transactor.callPrimary { session ->
            DbAdminComment.Companion.create(
                session = session,
                dbBrand = BrandQueries.referenceByIdFromToken(session, brandToken),
                userId = UserQueries.findIdByToken(session, userToken),
                comment = comment,
                reason = reason,
                actionDescription = actionDescription,
            )
        }
    }

    private fun createReportingParty(name: String): ReportingParty {
        return transactor.callPrimary { session ->
            val dbAdminReportingParty = dbAdminReportingPartyFactory.create(
                session = session,
                name = name,
            )
            wireAdapter.toWire(dbAdminReportingParty)
        }
    }

    private fun getReportingPartyByToken(token: Token<PRODUCT_DELISTING_REPORTING_PARTY>): ReportingParty {
        return transactor.callReplicaReadOnly { session ->
            ReportingPartyQueries.findByToken(session, token).let { wireAdapter.toWire(it) }
        }
    }

    private fun getReportingPartyByExactName(name: String): ReportingParty? {
        return transactor.callReplicaReadOnly { session ->
            ReportingPartyQueries.getReportingPartyByExactName(session, name)?.let { wireAdapter.toWire(it) }
        }
    }

    private fun validateBatchSize(
        productTokens: Set<Token<PRODUCT>>,
        actionMessage: String,
    ) {
        val maxAllowedProductTokens = settings.get(BULK_PRODUCT_DELISTING_MAX_BATCH_SIZE_082322)
        requireRequest(productTokens.size <= maxAllowedProductTokens) {
            "Cannot $actionMessage more than $maxAllowedProductTokens product tokens."
        }
    }

    private fun requireProductsBelongToBrand(productTokens: Set<Token<PRODUCT>>, brandToken: Token<BRAND>) {
        val productsNotBelongingToBrand = getProductsNotBelongingToBrand(brandToken, productTokens)

        requireRequest(productsNotBelongingToBrand.isEmpty()) {
            "Every product should belong to the same brand. " +
                "Products not belonging to brand $brandToken: $productsNotBelongingToBrand"
        }
    }

    private fun requireProductsNotDelisted(productTokens: Set<Token<PRODUCT>>) {
        val alreadyDelistedProductTokens = getDelistedProductsByProductTokens(productTokens)

        if (alreadyDelistedProductTokens.isNotEmpty()) {
            throw badRequest(alreadyDelistedProductTokens.toList(), "Some products are already delisted")
        }
    }

    private fun sendProductsDelistedEmail(
        brandToken: Token<BRAND>,
        delistReason: DelistedProduct.Reason,
        delistedProductTokens: Set<Token<PRODUCT>>,
        reportingPartyName: String?,
    ) {
        when (delistReason) {
            DelistedProduct.Reason.REASON_UNKNOWN,
            DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            -> {
                // This will be in the format "yyyyDDD", using a four digit year and three digit dayOfYear
                val ordinalDate = clock.currentDateTime().toString(ISODateTimeFormat.basicOrdinalDate())
                emailSender.sendNow(
                    template = BRAND_PRODUCTS_DELISTED,
                    toBrand = brandToken,
                    idempotenceToken = "$BRAND_PRODUCTS_DELISTED:$brandToken:$ordinalDate",
                )
            }
            DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
            DelistedProduct.Reason.TRADEMARK_INFRINGEMENT,
            -> {
                // In format "yyyyDDD'T'HHmmss'Z'", to allow multiple emails per day if needed
                val idempotenceDate = clock.currentDateTime()
                    .toString(ISODateTimeFormat.basicOrdinalDateTimeNoMillis())
                emailSender.sendNow(
                    template = BRAND_PRODUCTS_DELISTED_DMCA,
                    toBrand = brandToken,
                    data = BrandProductsDelistedDmcaEmailData(
                        brandToken = brandToken,
                        delistedProductTokens = delistedProductTokens.toList(),
                        delistReason = delistReason,
                        reportingPartyName = reportingPartyName,
                    ),
                    idempotenceToken = "$BRAND_PRODUCTS_DELISTED_DMCA:$brandToken:$idempotenceDate",
                )
            }
            DelistedProduct.Reason.PRICING_VIOLATION -> Unit
        }
    }

    /**
     * Saves the reporting party if it is new, or retrieves the token or name provided matches an
     * existing reporting party
     * @return the new or existing reporting party
     */
    private fun getOrCreateReportingParty(
        reportingParty: ReportingParty,
    ): ReportingParty {
        val token = reportingParty.token?.toValidatedRequiredToken<PRODUCT_DELISTING_REPORTING_PARTY>()

        if (token != null) {
            return getReportingPartyByToken(token)
        }

        val name = requireRequestNotNullOrEmpty(reportingParty.name) {
            "Must provide name for a new or existing reporting party if token is not set"
        }
        val existingReportingParty = getReportingPartyByExactName(name)
        return existingReportingParty ?: createReportingParty(name)
    }

    companion object {
        const val DEFAULT_DELIST_COMMENT = "Products delisted"
        const val DEFAULT_RELIST_COMMENT = "Products relisted"
    }
}
