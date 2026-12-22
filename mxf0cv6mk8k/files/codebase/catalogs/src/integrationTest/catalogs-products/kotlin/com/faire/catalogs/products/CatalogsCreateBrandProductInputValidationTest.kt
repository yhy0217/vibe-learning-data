package com.faire.catalogs.products

import com.faire.api.BadRequestException
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.endpoint.CreateBrandProductAction
import com.faire.catalogs.products.service.ProductOrderabilityCalculator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// 3036-09-07T12:59:59Z — the exact value that poison-pilled MySQL replication in FD-354871.
private const val YEAR_3036_EXPECTED_SHIP_DATE_MILLIS = 33_661_313_999_000L

/**
 * End-to-end coverage that catalogs rejects an `expectedShipDate` the monolith's MySQL `TIMESTAMP` column cannot
 * store — the FD-354871 poison-pill.
 *
 * The storage guard lives in [ProductOrderabilityCalculator], the single point every ingress funnels through when it
 * resolves the value written to the `expectedShipDate` column. It is deliberately independent of the "within 2 years"
 * business rule in [com.faire.catalogs.products.option_validation.service.ProductOptionOrderabilityValidator]: that rule is
 * gated by `shouldValidate` and is skipped for drafts, partial-mask updates, and the external API — exactly the paths
 * that let this poison-pill in. A storage-range violation is not a business-policy question; the row simply cannot be
 * persisted, so it must be rejected on every path regardless of that gate.
 *
 * These tests therefore drive a *draft* create, where the business rule is skipped, so the only thing that can reject
 * the out-of-range date is the storage invariant. A published create would be caught by the 2-year rule first and
 * would not prove the storage guard is wired. Both the brand-portal [CreateBrandProductAction] (via [BrandUserTester])
 * and the RPC/CRUD path used by the external API, shop-integration, and the bulk editor (via [ProductBuilder.build],
 * which goes through [CatalogsCRUDApiHelper]) are exercised, since a test that called the calculator directly would
 * stay green even if the guard were never wired in.
 *
 * Boundary and field-level edge cases live in the fast [ExpectedShipDateStorageValidatorTest] unit test; this class
 * only proves the storage guard is wired into the real create paths.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsCreateBrandProductInputValidationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `brand-portal draft create rejects an option expectedShipDate the MySQL column cannot store`() {
        val poisoned = preorderProduct(
            expectedShipDate = YEAR_3036_EXPECTED_SHIP_DATE_MILLIS.toDateTime(),
            lifecycleState = DRAFT,
        )

        assertThatThrownBy { brandUser.createProduct(poisoned) }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("expectedShipDate")
    }

    @Test
    fun `non-brand-portal draft create also rejects an option expectedShipDate the MySQL column cannot store`() {
        // The external API, shop-integration, and the bulk editor reach ProductManager via CatalogsCRUDApiHelper,
        // not the brand-portal helper; ProductBuilder.build() drives that path.
        assertThatThrownBy {
            productBuilderProvider.get()
                .setLifecycleState(DRAFT)
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("size", "s")),
                    orderabilityType = PREORDER,
                    expectedShipDate = YEAR_3036_EXPECTED_SHIP_DATE_MILLIS.toDateTime(),
                )
                .build(brand)
        }.isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("expectedShipDate")
    }

    @Test
    fun `create accepts an in-range option expectedShipDate`() {
        val created = brandUser.createProduct(preorderProduct()).product!!

        assertThat(created.options).isNotEmpty()
    }

    /**
     * A well-formed preorder product (default prices/taxonomy filled by [ProductBuilder.getDraftProduct]) whose only
     * variable is the option `expectedShipDate`, so a rejection can only come from that field's storage guard. The
     * [lifecycleState] lets a test choose a draft, where the 2-year business rule is skipped and the storage invariant
     * is the sole line of defense.
     */
    private fun preorderProduct(
        expectedShipDate: DateTime = clock.currentDateTime().plusDays(30),
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
    ): Product {
        return productBuilderProvider.get()
            .setLifecycleState(lifecycleState)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("size", "s")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDate,
            )
            .getDraftProduct(brand.token.id)
    }
}
