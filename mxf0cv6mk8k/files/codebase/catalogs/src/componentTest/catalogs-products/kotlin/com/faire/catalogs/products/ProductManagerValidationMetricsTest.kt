package com.faire.catalogs.products

import com.faire.api.isServiceException
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.metrics.ProductValidationBadRequestMetric
import com.faire.catalogs.products.metrics.ProductValidationErrorMetric
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.LifecycleState
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Operation
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.ValidationPhase
import com.faire.catalogs.products.metrics.ProductValidationMetric
import com.faire.catalogs.products.metrics.ProductValidationMetric.Labels
import com.faire.catalogs.products.metrics.ProductValidationMetric.Result
import com.faire.catalogs.products.service.ProductManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INCORRECT_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.WHOLESALE_PRICE_IS_NON_POSITIVE
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.CreatedWith.CREATED_WITH_UNKNOWN
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Labels as SharedLabels

private const val INVALID_GTIN = "123"
private const val UPDATED_PRODUCT_NAME = "Updated name"
private const val IDEMPOTENCE_TOKEN = "idempotent-create-key"
private val BRAND_PORTAL_SOURCE = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
)
private val SHOPIFY_SOURCE = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@ExtendWith(TestMetricsExtension::class)
internal class ProductManagerValidationMetricsTest {
    @MiskTestModule
    private val module = ProductManagerTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productManager: ProductManager

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `successful create records valid outcomes before and after the write`() {
        productManager.createProduct(newDraftProduct(), BRAND_PORTAL_SOURCE)

        assertPassOutcome(
            Operation.CREATE,
            ValidationPhase.PRE_CREATE,
            LifecycleState.DRAFT,
            BRAND_PORTAL_SINGLE_PRODUCT,
            Result.VALID,
        )
        assertPassOutcome(
            Operation.CREATE,
            ValidationPhase.POST_UPDATE,
            LifecycleState.DRAFT,
            BRAND_PORTAL_SINGLE_PRODUCT,
            Result.VALID,
        )
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(2)
        assertNoFailureBreakdownMetrics()
    }

    @Test
    fun `idempotent create replay returns existing product without emitting duplicate metrics`() {
        val draftWithIdempotence = newDraftProduct().copy(idempotenceToken = IDEMPOTENCE_TOKEN)
        val created = productManager.createProduct(draftWithIdempotence, BRAND_PORTAL_SOURCE)
        RecordedMetrics.clear()

        val replayed = productManager.createProduct(draftWithIdempotence, BRAND_PORTAL_SOURCE)

        assertThat(replayed.token).isEqualTo(created.token)
        assertNoValidationMetrics()
    }

    @Test
    fun `invalid create throws the first failure and records each distinct validation error type`() {
        val draft = newDraftProduct()
        val invalidProduct = draft.copy(
            name = "",
            options = listOf(draft.options.single().copy(gtin = INVALID_GTIN)),
        )

        val exception = assertThrows<ProductValidationException> {
            productManager.createProduct(invalidProduct, SHOPIFY_SOURCE)
        }

        assertValidationFailure(exception, NAME_IS_MISSING, GTIN_INCORRECT_LENGTH)
        assertPassOutcome(
            Operation.CREATE,
            ValidationPhase.PRE_CREATE,
            LifecycleState.DRAFT,
            BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            Result.INVALID,
        )
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(1)
        assertValidationError(
            Operation.CREATE,
            ValidationPhase.PRE_CREATE,
            LifecycleState.DRAFT,
            BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            NAME_IS_MISSING,
        )
        assertValidationError(
            Operation.CREATE,
            ValidationPhase.PRE_CREATE,
            LifecycleState.DRAFT,
            BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            GTIN_INCORRECT_LENGTH,
        )
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).hasSize(2)
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).isNullOrEmpty()
    }

    @Test
    fun `successful partial update records input and persisted lifecycle states`() {
        val product = createDraftForUpdate()
        val update = BrandProductUpdate(
            token = product.token,
            name = UPDATED_PRODUCT_NAME,
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::name).build(),
        )

        val updatedProduct = productManager.updateProduct(update)

        assertThat(updatedProduct.name).isEqualTo(UPDATED_PRODUCT_NAME)
        assertPassOutcome(
            Operation.UPDATE,
            ValidationPhase.PRE_UPDATE,
            LifecycleState.UNSPECIFIED,
            CREATED_WITH_UNKNOWN,
            Result.VALID,
        )
        assertPassOutcome(
            Operation.UPDATE,
            ValidationPhase.POST_UPDATE,
            LifecycleState.DRAFT,
            CREATED_WITH_UNKNOWN,
            Result.VALID,
        )
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(2)
        assertNoFailureBreakdownMetrics()
    }

    @Test
    fun `invalid partial update preserves price failure precedence and records each distinct validation error type`() {
        val product = createDraftForUpdate()
        val update = BrandProductUpdate(
            token = product.token,
            options = listOf(
                BrandProductOptionUpdate(
                    token = product.options.single().token,
                    prices = listOf(buildUsaPrice(wholesalePriceMinor = -1, retailPriceMinor = 100)),
                    gtin = INVALID_GTIN,
                    updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                        .add(BrandProductOptionUpdate::prices)
                        .add(BrandProductOptionUpdate::gtin)
                        .build(),
                ),
            ),
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build(),
        )

        val exception = assertThrows<ProductValidationException> {
            productManager.updateProduct(update, source = SHOPIFY_SOURCE)
        }

        assertValidationFailure(exception, WHOLESALE_PRICE_IS_NON_POSITIVE, GTIN_INCORRECT_LENGTH)
        assertPassOutcome(
            Operation.UPDATE,
            ValidationPhase.PRE_UPDATE,
            LifecycleState.UNSPECIFIED,
            BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            Result.INVALID,
        )
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(1)
        assertValidationError(
            Operation.UPDATE,
            ValidationPhase.PRE_UPDATE,
            LifecycleState.UNSPECIFIED,
            BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            WHOLESALE_PRICE_IS_NON_POSITIVE,
        )
        assertValidationError(
            Operation.UPDATE,
            ValidationPhase.PRE_UPDATE,
            LifecycleState.UNSPECIFIED,
            BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            GTIN_INCORRECT_LENGTH,
        )
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).hasSize(2)
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).isNullOrEmpty()
    }

    @Test
    fun `post-update validation failure rolls back the write and emits post-update metrics once`() {
        val product = createDraftForUpdate()
        val update = BrandProductUpdate(
            token = product.token,
            name = "",
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::name).build(),
        )

        assertThatThrownBy { productManager.updateProduct(update) }
            .isServiceException(NAME_IS_MISSING)
        val persistedName = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, requireNotNull(product.token).toToken()).name
        }
        assertThat(persistedName).isEqualTo(product.name)
        assertPassOutcome(
            Operation.UPDATE,
            ValidationPhase.PRE_UPDATE,
            LifecycleState.UNSPECIFIED,
            CREATED_WITH_UNKNOWN,
            Result.VALID,
        )
        assertPassOutcome(
            Operation.UPDATE,
            ValidationPhase.POST_UPDATE,
            LifecycleState.DRAFT,
            CREATED_WITH_UNKNOWN,
            Result.INVALID,
        )
        assertThat(RecordedMetrics[ProductValidationMetric.name]).hasSize(2)
        assertValidationError(
            Operation.UPDATE,
            ValidationPhase.POST_UPDATE,
            LifecycleState.DRAFT,
            CREATED_WITH_UNKNOWN,
            NAME_IS_MISSING,
        )
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).hasSize(1)
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).isNullOrEmpty()
    }

    private fun newDraftProduct(): BrandProductUpdate {
        val brand = brandBuilderProvider.get().build()
        return productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .getDraftProduct(brand.token.id)
            .toBrandProductUpdate()
    }

    private fun createDraftForUpdate(): Product {
        val product = productManager.createProduct(newDraftProduct(), BRAND_PORTAL_SOURCE)
        RecordedMetrics.clear()
        return product
    }

    private fun assertValidationFailure(exception: ProductValidationException, primary: Type, secondary: Type) {
        with(exception) {
            assertThat(type).isEqualTo(primary)
            assertThat(suppressed.map { (it as ProductValidationException).type }).containsExactly(secondary)
        }
    }

    private fun assertPassOutcome(
        operation: Operation,
        phase: ValidationPhase,
        lifecycleState: LifecycleState,
        createdWith: CreatedWith,
        result: Result,
    ) {
        assertThatMetric(ProductValidationMetric)
            .withLabels(
                SharedLabels.OPERATION withValue operation,
                SharedLabels.VALIDATION_PHASE withValue phase,
                SharedLabels.LIFECYCLE_STATE withValue lifecycleState,
                SharedLabels.CREATED_WITH withValue createdWith,
                Labels.RESULT withValue result,
            )
            .hasCountOf(1)
    }

    private fun assertValidationError(
        operation: Operation,
        phase: ValidationPhase,
        lifecycleState: LifecycleState,
        createdWith: CreatedWith,
        errorType: Type,
    ) {
        assertThatMetric(ProductValidationErrorMetric)
            .withLabels(
                SharedLabels.OPERATION withValue operation,
                SharedLabels.VALIDATION_PHASE withValue phase,
                SharedLabels.LIFECYCLE_STATE withValue lifecycleState,
                SharedLabels.CREATED_WITH withValue createdWith,
                ProductValidationErrorMetric.Labels.ERROR_TYPE withValue errorType,
            )
            .hasCountOf(1)
    }

    private fun assertNoValidationMetrics() {
        assertThat(RecordedMetrics[ProductValidationMetric.name]).isNullOrEmpty()
        assertNoFailureBreakdownMetrics()
    }

    private fun assertNoFailureBreakdownMetrics() {
        assertThat(RecordedMetrics[ProductValidationErrorMetric.name]).isNullOrEmpty()
        assertThat(RecordedMetrics[ProductValidationBadRequestMetric.name]).isNullOrEmpty()
    }
}
