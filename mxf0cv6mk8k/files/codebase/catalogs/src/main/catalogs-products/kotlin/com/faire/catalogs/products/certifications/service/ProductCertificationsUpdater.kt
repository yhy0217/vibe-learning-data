package com.faire.catalogs.products.certifications.service

import com.faire.api.ApiException
import com.faire.catalogs.persistence.queries.ProductCertificationQueries
import com.faire.catalogs.persistence.replicated.entities.DbProductCertification
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCertificationType
import com.faire.taxes.USMCAConstants
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ProductCertificationsUpdater @Inject constructor(
    private val productFetcher: CatalogProductFetcher,
    private val clock: Clock,
    private val transactor: Transactor,
    private val productCertificationFactory: DbProductCertification.Factory,
) {
    fun updateProductCertifications(
        brandToken: Token<TokenType.BRAND>,
        productToken: Token<TokenType.PRODUCT>,
        productCertifications: List<ProductCertificationType>,
    ) {
        transactor.callPrimary { session ->
            validateProductCertificationUpdate(session, productToken, productCertifications)

            val existingCertifications = ProductCertificationQueries.findByProductToken(session, productToken)

            logger.info(
                message = "Updating product certifications for $productToken",
                metadata = mapOf(
                    "oldCertifications" to existingCertifications,
                    "newCertifications" to productCertifications,
                    "productToken" to productToken,
                    "brandToken" to brandToken,
                ),
            )

            val existingCertificationsByType = existingCertifications
                .associateBy { it.certificationType }

            val requestedCertificationTypes = productCertifications.toSet()

            // Create or restore certifications that are in the request
            for (certificationType in requestedCertificationTypes) {
                val existingCertification = existingCertificationsByType[certificationType]
                if (existingCertification == null) {
                    productCertificationFactory.create(session, productToken, certificationType)
                } else if (existingCertification.deletedAt != null) {
                    existingCertification.deletedAt = null
                    session.update(existingCertification)
                }
            }

            // Soft delete certifications that are not in the request
            for (existingCertification in existingCertifications) {
                if (existingCertification.certificationType !in requestedCertificationTypes &&
                    existingCertification.deletedAt == null
                ) {
                    existingCertification.deletedAt = clock.currentDateTime()
                    session.update(existingCertification)
                }
            }
        }
    }

    fun removeSingleCertification(
        productToken: Token<TokenType.PRODUCT>,
        certification: ProductCertificationType,
    ) {
        transactor.callPrimary { session ->
            ProductCertificationQueries
                .findActiveByProductTokens(session, listOf(productToken))
                .asSequence()
                .filter { it.certificationType == certification }
                .forEach { existingCertification ->
                    logger.info(
                        "Product ${existingCertification.productToken} updated to non-USMCA made-in country. " +
                            "Removing ${certification.name} certification.",
                    )
                    existingCertification.deletedAt = clock.currentDateTime()
                    session.update(existingCertification)
                }
        }
    }

    private fun validateProductCertificationUpdate(
        session: ReadSession,
        productToken: Token<TokenType.PRODUCT>,
        productCertifications: List<ProductCertificationType>,
    ) {
        val dbProduct = productFetcher.findByToken(session, productToken)
        if (productCertifications.contains(ProductCertificationType.USMCA) &&
            dbProduct.madeInCountry !in USMCAConstants.USMCA_COUNTRIES
        ) {
            throw ApiException.conflict(
                "Attempted to add USMCA certification when madeInCountry is not a USMCA country!",
            )
        }
    }
}
