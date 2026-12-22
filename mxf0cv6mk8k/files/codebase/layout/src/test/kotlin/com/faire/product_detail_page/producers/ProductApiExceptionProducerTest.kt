package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.common.UserTranslateStringUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.data.Brand
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOrderabilityCounts
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Test Brand"
private const val PRODUCT_NAME = "Test Product"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductApiExceptionProducerTest {
    private val sessionData = mockk<SessionData>(relaxed = true)

    private val producer = ProductApiExceptionProducer()

    private val brand = Brand(name = BRAND_NAME)

    @BeforeEach
    fun setUp() {
        every { sessionData.isBrand } returns false
        every { sessionData.isFaireWorker } returns false
    }

    @Test
    fun `produces no exception for a published product`() {
        assertThat(produce(LifecycleState.PUBLISHED)).isNull()
    }

    @Test
    fun `produces not found for a draft product viewed by a retailer`() {
        assertThat(produce(LifecycleState.DRAFT)).isNotNull()
    }

    @Test
    fun `produces not found for an unpublished product viewed by a retailer`() {
        assertThat(produce(LifecycleState.UNPUBLISHED)).isNotNull()
    }

    /**
     * An absent lifecycle state is treated as soft-deleted rather than as publishable, so an unreplicated value
     * fails closed.
     */
    @Test
    fun `produces not found when the lifecycle state is absent`() {
        assertThat(produce(lifecycleState = null)).isNotNull()
    }

    @Test
    fun `produces no exception for a draft product viewed by its brand`() {
        every { sessionData.isBrand } returns true

        assertThat(produce(LifecycleState.DRAFT)).isNull()
    }

    @Test
    fun `produces no exception for an unpublished product viewed by a faire worker`() {
        every { sessionData.isFaireWorker } returns true

        assertThat(produce(LifecycleState.UNPUBLISHED)).isNull()
    }

    @Test
    fun `produces not found for a soft-deleted product even for its brand`() {
        every { sessionData.isBrand } returns true

        assertThat(produce(LifecycleState.SOFT_DELETED)).isNotNull()
    }

    /**
     * A preorder-only product on a brand whose preorders the retailer cannot see is forbidden, not missing, so
     * the copy can name the brand to contact.
     */
    @Test
    fun `produces forbidden for a hidden preorder-only product`() {
        val result = produce(
            LifecycleState.PUBLISHED,
            counts = counts(preorderable = 3L, immediatelyOrderable = 0L),
            shouldHidePreorderableProduct = true,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.message).contains(BRAND_NAME)
    }

    @Test
    fun `produces no exception for a preorder product the page is not hiding`() {
        val result = produce(
            LifecycleState.PUBLISHED,
            counts = counts(preorderable = 3L, immediatelyOrderable = 0L),
            shouldHidePreorderableProduct = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `produces no exception when the product has no preorderable options`() {
        val result = produce(
            LifecycleState.PUBLISHED,
            counts = counts(preorderable = 0L, immediatelyOrderable = 0L),
            shouldHidePreorderableProduct = true,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `produces no exception when the product also has immediately orderable options`() {
        val result = produce(
            LifecycleState.PUBLISHED,
            counts = counts(preorderable = 3L, immediatelyOrderable = 2L),
            shouldHidePreorderableProduct = true,
        )

        assertThat(result).isNull()
    }

    /**
     * The counts live in their own replica, so a product with no counts row arrives here as null. That must read
     * as "not a hidden preorder-only product" rather than as zero immediately-orderable options — reading it off
     * the replicated product instead, where it is always null, would forbid access to every such product.
     */
    @Test
    fun `produces no exception when the orderability counts are absent`() {
        val result = produce(
            LifecycleState.PUBLISHED,
            counts = null,
            shouldHidePreorderableProduct = true,
        )

        assertThat(result).isNull()
    }

    private fun produce(
        lifecycleState: LifecycleState?,
        counts: ProductOrderabilityCounts? = null,
        shouldHidePreorderableProduct: Boolean = false,
    ): ApiException? {
        return producer.produces(
            sessionData = sessionData,
            baseProductData = baseProductData(lifecycleState, counts),
            shouldHidePreorderableProduct = shouldHidePreorderableProduct,
            brand = brand,
        )
    }

    private fun baseProductData(
        lifecycleState: LifecycleState?,
        counts: ProductOrderabilityCounts?,
    ): BaseProductProducer.BaseProductData {
        return BaseProductProducer.BaseProductData(
            product = LayoutProduct(lifecycleState = lifecycleState),
            userTranslatedProductName = UserTranslateStringUtils.createForLocale(
                translatedString = PRODUCT_NAME,
                translatedLocaleId = null,
                originalString = PRODUCT_NAME,
                originalLocaleId = null,
            ),
            productMadeIn = Country.USA,
            productOrderabilityCounts = counts,
        )
    }

    private fun counts(preorderable: Long, immediatelyOrderable: Long): ProductOrderabilityCounts {
        return ProductOrderabilityCounts(
            preorderableOptionsCount = preorderable,
            immediatelyOrderableOptionsCount = immediatelyOrderable,
        )
    }
}
