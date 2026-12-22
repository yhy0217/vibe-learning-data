package com.faire.catalogs.products.certifications.service

import com.faire.address.Country
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.certifications.RemoveProductUSMCACertificationJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.taxes.USMCAConstants
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val logger = Logger.getLogger(ProductArea.PRODUCTS)
private val MADE_IN_COUNTRY_NAME = DbCatalogProduct::madeInCountry.name

/**
 * Hibernate event listener that monitors changes to product madeInCountry.
 *
 * When a product's madeInCountry changes from a USMCA country to a non-USMCA country,
 * publishes a job to remove the USMCA certification for that product.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class ProductMadeInCountryChangeEventListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        val product = event.entity as? DbCatalogProduct ?: return

        val propertyNamesWithIndex = event.persister.propertyNames.withIndex()
        val madeInCountryIndex = propertyNamesWithIndex.firstOrNull { nameWithIndex ->
            nameWithIndex.value == MADE_IN_COUNTRY_NAME
        }?.index ?: return

        val oldCountry = event.oldState[madeInCountryIndex] as? Country
        val newCountry = event.state[madeInCountryIndex] as? Country

        if (oldCountry == newCountry) return

        val wasUSMCAEligible = oldCountry in USMCAConstants.USMCA_COUNTRIES
        val isUSMCAEligible = newCountry in USMCAConstants.USMCA_COUNTRIES

        if (wasUSMCAEligible && !isUSMCAEligible) {
            logger.info(
                "Product madeInCountry changed from USMCA-eligible ($oldCountry) to non-USMCA ($newCountry). " +
                    "Publishing job to remove USMCA certification for product: ${product.token}",
            )

            jobPublisherProvider.get().publish(
                RemoveProductUSMCACertificationJob(
                    brandToken = product.brandToken,
                    productToken = product.token,
                ),
            )
        }
    }
}
