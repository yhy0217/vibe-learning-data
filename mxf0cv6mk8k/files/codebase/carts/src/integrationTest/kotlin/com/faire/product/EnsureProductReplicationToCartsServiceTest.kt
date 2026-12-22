package com.faire.product

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.replication.EnsureProductReplicationToCartsService
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.singleProductOptionOrNull
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.eventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.entities.FakeInternalEntityServiceApi
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.internal_service.EntitiesResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class EnsureProductReplicationToCartsServiceTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var ensureProductReplicationToCartsService: EnsureProductReplicationToCartsService

    @Inject
    private lateinit var internalEntityServiceApi: FakeInternalEntityServiceApi

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `checkAndForceProductsReplication calls monolith first, and then catalogs`() {
        // Given
        val monolithProduct = serviceEventFixture.createProduct()
        val monolithProductOption = serviceEventFixture.createProductOption(productToken = monolithProduct.token)
        val catalogsProduct = serviceEventFixture.createProduct()
        val catalogsProductOption = serviceEventFixture.createProductOption(productToken = catalogsProduct.token)

        simulateUnreplicatedFromMonolith(monolithProductOption.token)
        simulateUnreplicatedFromCatalogs(catalogsProductOption.token)

        // When
        ensureProductReplicationToCartsService.checkAndForceProductOptionReplication(
            setOf(monolithProductOption.token, catalogsProductOption.token),
        )

        // Then
        confirmOptionExists(monolithProductOption.token)
        confirmOptionExists(catalogsProductOption.token)
    }

    private fun confirmOptionExists(productOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbProductOption = session.createYawnCriteria(DbProductOptionTable) { options ->
                addEq(options.token, productOptionToken)
            }.uniqueResult()
            checkNotNull(dbProductOption)
        }
    }

    private fun simulateUnreplicatedFromMonolith(productOptionToken: Token<PRODUCT_OPTION>) {
        // Force delete the product option to simulate replication delay
        deleteOptionRows(productOptionToken)
        val optionEvent = serviceEventFixture.singleProductOptionOrNull(productOptionToken)!!
        internalEntityServiceApi.addFakeEntityResponse(
            productOptionToken.id,
            listOf(
                EntitiesResponse(
                    entityStreamName = eventStreamName(optionEvent.javaClass).streamName,
                    entityJson = gson.toJson(optionEvent),
                ),
            ),
        )
    }

    private fun simulateUnreplicatedFromCatalogs(productOptionToken: Token<PRODUCT_OPTION>) {
        // Force delete the product option to simulate replication delay
        deleteOptionRows(productOptionToken)
        // the fake catalogs service already looks at the service event fixture to get the payload, so no further action
        // is required.
    }

    private fun deleteOptionRows(productOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            // Force deleting the product option to simulate replication delay
            session.withoutIndexChecking {
                val dbProductOption = createYawnCriteria(DbProductOptionTable) { options ->
                    addEq(options.token, productOptionToken)
                }.uniqueResult()!!
                for (price in dbProductOption.prices) {
                    session.delete(price)
                }
                val dbProductOptionLocalizedVariationFields =
                    createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { field ->
                        val options = join(field.productOption)
                        addEq(options.token, dbProductOption.token)
                    }.list()
                for (dbProductOptionLocalizedVariationField in dbProductOptionLocalizedVariationFields) {
                    session.delete(dbProductOptionLocalizedVariationField)
                }
                session.delete(dbProductOption)
                val dbProductOptionFlattened = createYawnCriteria(DbProductOptionFlattenedTable) { options ->
                    addEq(options.token, productOptionToken)
                }.uniqueResult()!!
                session.delete(dbProductOptionFlattened)
            }
        }
    }
}
