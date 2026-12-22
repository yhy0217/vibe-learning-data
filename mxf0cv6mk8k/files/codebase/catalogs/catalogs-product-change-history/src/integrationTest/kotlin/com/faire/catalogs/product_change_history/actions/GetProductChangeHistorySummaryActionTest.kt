package com.faire.catalogs.product_change_history.actions

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.ProductChangeHistoryTestHelper
import com.faire.catalogs.product_change_history.getProductChangeHistorySummary
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class GetProductChangeHistorySummaryActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var productChangeHistoryTestHelper: ProductChangeHistoryTestHelper

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUserTester = brandUserTesterFactory.signUp(brand)
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `returns empty response when no change history exists`() {
        val response = brandUserTester.getProductChangeHistorySummary(
            productToken = productToken,
        )

        assertThat(response.changeVersions).isEmpty()
        assertThat(response.paginationData).isNull()
    }

    @Test
    fun `returns single version with multiple field changes`() {
        val baseTime = clock.currentDateTime()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, baseTime),
                productChangeHistoryTestHelper.inventoryChange(productToken, "version-1", 10L, 20L, baseTime),
            ),
        )

        val response = brandUserTester.getProductChangeHistorySummary(
            productToken = productToken,
        )

        assertThat(response.changeVersions).hasSize(1)
        with(response.changeVersions.single()) {
            assertThat(versionId).isEqualTo("version-1")
            assertThat(fieldChanges).hasSize(2)
            assertThat(changedAt).isEqualTo(baseTime.millis)
        }
    }

    @Test
    fun `throws badRequest when only 1 pagination param is passed`() {
        assertThatThrownBy {
            brandUserTester.getProductChangeHistorySummary(
                productToken = productToken,
                maxVersionId = "version-1",
                maxChangedAtTimestamp = null,
            )
        }.isBadRequest("Either both max_version_id and max_changed_at_timestamp should be provided, or neither.")

        assertThatThrownBy {
            brandUserTester.getProductChangeHistorySummary(
                productToken = productToken,
                maxVersionId = null,
                maxChangedAtTimestamp = clock.currentTimeMillis(),
            )
        }.isBadRequest("Either both max_version_id and max_changed_at_timestamp should be provided, or neither.")
    }

    @Test
    fun `throws 404 when brand does not own product`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = productBuilderProvider.get().build(otherBrand)
        val otherBrandProductToken = otherBrandProduct.token!!.toToken<PRODUCT>()

        assertThatThrownBy {
            brandUserTester.getProductChangeHistorySummary(
                productToken = otherBrandProductToken,
            )
        }.isNotFound()
    }

    @Test
    fun `throws 401 when anonymous user tries to access product change history summary`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        assertThatThrownBy {
            anonymousUser.getProductChangeHistorySummary(
                brandToken = brandToken,
                productToken = productToken,
            )
        }.isUnauthorized()
    }
}
