package com.faire.catalogs.products.lead_time

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeUpdateService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS
import com.faire.product.exceptions.ProductValidationException.Type.LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductLeadTimeConfig
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LOWER_BOUND_LEAD_TIME_DAYS = 3L
private const val UPPER_BOUND_LEAD_TIME_DAYS = 7L

private object ProductLeadTimeUpdateServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeUpdateServiceTest {
    @MiskTestModule
    private val module = ProductLeadTimeUpdateServiceTestModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productLeadTimeFactory: DbProductLeadTime.Factory

    @Inject
    private lateinit var productLeadTimeUpdateService: ProductLeadTimeUpdateService

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `upsert without active customizations is rejected`() {
        val product = productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            updateLeadTime(
                product = product,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                    upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                ),
            )
        }.isServiceException(CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS)
    }

    @Test
    fun `lower bound greater than upper bound rejects upsert`() {
        val product = buildProductWithActiveCustomization()

        assertThatThrownBy {
            updateLeadTime(
                product = product,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = 10L,
                    upperBoundLeadTimeDays = 5L,
                ),
            )
        }.isServiceException(LOWER_BOUND_LEAD_TIME_DAYS_GREATER_THAN_UPPER_BOUND)
    }

    @Test
    fun `negative lower bound rejects upsert`() {
        val product = buildProductWithActiveCustomization()

        assertThatThrownBy {
            updateLeadTime(
                product = product,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = -1L,
                    upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                ),
            )
        }.isBadRequest("lowerBoundLeadTimeDays must be non-negative, got: -1")
    }

    @Test
    fun `negative upper bound rejects upsert`() {
        val product = buildProductWithActiveCustomization()

        assertThatThrownBy {
            updateLeadTime(
                product = product,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                    upperBoundLeadTimeDays = -5L,
                ),
            )
        }.isBadRequest("upperBoundLeadTimeDays must be non-negative, got: -5")
    }

    @Test
    fun `unknown product token is rejected`() {
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            productLeadTimeUpdateService.updateProductLeadTime(
                productToken = productToken,
                leadTimeConfig = ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                    upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
                ),
            )
        }.isBadRequest("Product not found: ${productToken.id}")
    }

    @Test
    fun `valid config upserts product_lead_time row`() {
        val product = buildProductWithActiveCustomization()
        val productToken = product.token!!.toToken<PRODUCT>()

        updateLeadTime(
            product = product,
            leadTimeConfig = ProductLeadTimeConfig(
                lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
            ),
        )

        with(loadLeadTime(productToken)!!) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(LOWER_BOUND_LEAD_TIME_DAYS)
            assertThat(upperBoundLeadTimeDays).isEqualTo(UPPER_BOUND_LEAD_TIME_DAYS)
        }
    }

    @Test
    fun `lower-only config upserts product_lead_time row`() {
        val product = buildProductWithActiveCustomization()
        val productToken = product.token!!.toToken<PRODUCT>()

        updateLeadTime(
            product = product,
            leadTimeConfig = ProductLeadTimeConfig(
                lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
            ),
        )

        with(loadLeadTime(productToken)!!) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(LOWER_BOUND_LEAD_TIME_DAYS)
            assertThat(upperBoundLeadTimeDays).isNull()
        }
    }

    @Test
    fun `upper-only config upserts product_lead_time row`() {
        val product = buildProductWithActiveCustomization()
        val productToken = product.token!!.toToken<PRODUCT>()

        updateLeadTime(
            product = product,
            leadTimeConfig = ProductLeadTimeConfig(
                upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
            ),
        )

        with(loadLeadTime(productToken)!!) {
            assertThat(lowerBoundLeadTimeDays).isNull()
            assertThat(upperBoundLeadTimeDays).isEqualTo(UPPER_BOUND_LEAD_TIME_DAYS)
        }
    }

    @Test
    fun `null leadTimeConfig soft deletes existing row`() {
        val product = buildProductWithActiveCustomization()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedLeadTime(productToken)

        updateLeadTime(
            product = product,
            leadTimeConfig = null,
        )

        assertThat(loadLeadTime(productToken)).isNull()
        assertThat(loadLeadTime(productToken, includeDeleted = true)!!.deleted).isTrue()
    }

    @Test
    fun `both-null bounds soft delete existing row`() {
        val product = buildProductWithActiveCustomization()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedLeadTime(productToken)

        updateLeadTime(
            product = product,
            leadTimeConfig = ProductLeadTimeConfig(
                lowerBoundLeadTimeDays = null,
                upperBoundLeadTimeDays = null,
            ),
        )

        assertThat(loadLeadTime(productToken)).isNull()
        assertThat(loadLeadTime(productToken, includeDeleted = true)!!.deleted).isTrue()
    }

    @Test
    fun `upsert restores soft-deleted row`() {
        val product = buildProductWithActiveCustomization()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedLeadTime(productToken)

        updateLeadTime(
            product = product,
            leadTimeConfig = null,
        )

        val deletedRowId = loadLeadTime(productToken, includeDeleted = true)!!.rowId

        updateLeadTime(
            product = product,
            leadTimeConfig = ProductLeadTimeConfig(
                lowerBoundLeadTimeDays = 6L,
                upperBoundLeadTimeDays = 9L,
            ),
        )

        with(loadLeadTime(productToken)!!) {
            assertThat(deleted).isFalse()
            assertThat(rowId).isEqualTo(deletedRowId)
            assertThat(lowerBoundLeadTimeDays).isEqualTo(6L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(9L)
        }
    }

    private fun buildProductWithActiveCustomization(): Product {
        val customization = ProductCustomization(
            fieldName = "Engraving",
            active = true,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        return productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brand)
    }

    private fun updateLeadTime(
        product: Product,
        leadTimeConfig: ProductLeadTimeConfig?,
    ) {
        productLeadTimeUpdateService.updateProductLeadTime(
            productToken = product.token!!.toToken(),
            leadTimeConfig = leadTimeConfig,
        )
    }

    private fun seedLeadTime(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 2L,
                upperBoundLeadTimeDays = 4L,
            )
        }
    }

    private fun loadLeadTime(
        productToken: Token<PRODUCT>,
        includeDeleted: Boolean = false,
    ): LoadedLeadTime? {
        return transactor.callPrimaryReadOnly { session ->
            val dbLeadTime = ProductLeadTimeQueries.findByProductToken(
                session = session,
                productToken = productToken,
                includeDeleted = includeDeleted,
            )
            dbLeadTime?.let {
                LoadedLeadTime(
                    lowerBoundLeadTimeDays = it.lowerBoundLeadTimeDays,
                    upperBoundLeadTimeDays = it.upperBoundLeadTimeDays,
                    deleted = it.deleted,
                    rowId = it.id.longValue(),
                )
            }
        }
    }
}

private data class LoadedLeadTime(
    val lowerBoundLeadTimeDays: Long?,
    val upperBoundLeadTimeDays: Long?,
    val deleted: Boolean,
    val rowId: Long,
)
