package com.faire.catalogs.products

import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.persistence.geo_restrictions.ProductGeoRestrictionTestHelper
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionsService
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.service.ProductUpdateConverter.toValidatedProductUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.external.BatchOperationItemQueries
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateItemJobHandlerGeoRestrictionsTest {
    @MiskTestModule
    private val module = CatalogsBuildersComponentTestModule

    @Inject private lateinit var brandBuilderProvider: Provider<BrandBuilder>
    @Inject private lateinit var productBuilderProvider: Provider<ProductBuilder>
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var batchOperationFactory: DbBatchOperation.Factory
    @Inject private lateinit var eventBus: TestEventBus
    @Inject private lateinit var geoRestrictionsService: ProductGeoRestrictionsService
    @Inject private lateinit var restrictionTestHelper: ProductGeoRestrictionTestHelper
    @Inject private lateinit var handler: ProductBatchUpdateItemJobHandler

    private val initialRestriction = GeoConstraint(country = ISO3166Alpha3.CAN)
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
        geoRestrictionsService.updateGeoRestrictions(productToken, brandToken, listOf(initialRestriction))
        assertThat(eventBus.takeEvents<ProductGeoRestrictionEvent>()).hasSize(1)
    }

    @Test
    fun `replaces all stored restrictions and records success`() {
        val restrictions = listOf(
            GeoConstraint(country = ISO3166Alpha3.USA, stateOrProvince = StateOrProvince.USA_CA),
            GeoConstraint(country = ISO3166Alpha3.MEX),
        )
        val job = jobFor(ProductUpdate(patchGeoRestrictions = true, geoRestrictions = restrictions))

        assertThat(handler.handle(job).state).isEqualTo(RunState.DONE)

        assertThat(geoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken))
            .containsExactlyInAnyOrderElementsOf(restrictions)
        assertThat(eventBus.listPublishedEvents<ProductGeoRestrictionEvent>()).hasSize(3)
        transactor.callPrimaryReadOnly { session ->
            val item = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session,
                job.batchOperationToken,
                productToken.id,
            )
            assertThat(item.resultUrl).isNotNull()
        }
    }

    @Test
    fun `clears the stored restrictions when the patch is empty`() {
        val job = jobFor(ProductUpdate(patchGeoRestrictions = true))

        assertThat(handler.handle(job).state).isEqualTo(RunState.DONE)

        assertThat(geoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)).isEmpty()
        assertThat(eventBus.listPublishedEvents<ProductGeoRestrictionEvent>().single().isActive).isFalse()
    }

    @Test
    fun `rerunning the stored list keeps the original row and publishes no change event`() {
        val stored = geoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)
        val originalIds = restrictionTestHelper.getActiveRestrictionIds(productToken)
        val job = jobFor(ProductUpdate(patchGeoRestrictions = true, geoRestrictions = stored))

        assertThat(handler.handle(job).state).isEqualTo(RunState.DONE)

        assertThat(restrictionTestHelper.getActiveRestrictionIds(productToken)).isEqualTo(originalIds)
        assertThat(eventBus.listPublishedEvents<ProductGeoRestrictionEvent>()).isEmpty()
    }

    @Test
    fun `leaves restrictions unchanged when the patch flag is false`() {
        val ignored = GeoConstraint(country = ISO3166Alpha3.MEX)
        val job = jobFor(ProductUpdate(patchGeoRestrictions = false, geoRestrictions = listOf(ignored)))

        assertThat(handler.handle(job).state).isEqualTo(RunState.DONE)

        assertThat(geoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken))
            .containsExactly(initialRestriction)
        assertThat(eventBus.listPublishedEvents<ProductGeoRestrictionEvent>()).isEmpty()
    }

    @Test
    fun `records a geo write failure on the product without changing its restrictions`() {
        val job = jobFor(ProductUpdate(patchGeoRestrictions = true, geoRestrictions = listOf(GeoConstraint())))

        assertThat(handler.handle(job).state).isEqualTo(RunState.ABORTED)

        transactor.callPrimaryReadOnly { session ->
            val item = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
                session,
                job.batchOperationToken,
                productToken.id,
            )
            assertThat(item.errorMessage)
                .isEqualTo("Geo restrictions update failed: Could not update product $productToken")
        }
        assertThat(geoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken))
            .containsExactly(initialRestriction)
        assertThat(eventBus.listPublishedEvents<ProductGeoRestrictionEvent>()).isEmpty()
    }

    private fun jobFor(update: ProductUpdate): ProductBatchUpdateItemJob {
        val batchOperationToken = transactor.callPrimary { session ->
            batchOperationFactory.create(
                session = session,
                userToken = Token.generate<USER>(),
                itemTokens = setOf(productToken.id),
            ).token
        }
        return ProductBatchUpdateItemJob(
            batchOperationToken = batchOperationToken,
            validatedProductUpdate = update.toValidatedProductUpdate(productToken),
            localeKey = null,
            productCreationSource = null,
        )
    }
}
