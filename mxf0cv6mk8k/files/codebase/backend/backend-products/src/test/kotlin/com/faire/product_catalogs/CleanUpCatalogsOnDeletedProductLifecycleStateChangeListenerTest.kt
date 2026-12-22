package com.faire.product_catalogs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.WriteSession
import com.faire.persistence.toId
import com.faire.product.DbBackendProduct
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class CleanUpCatalogsOnDeletedProductLifecycleStateChangeListenerTest {
    private val jobPublisher = NoopJobPublisher()
    private val listener = CleanUpCatalogsOnDeletedProductLifecycleStateChangeListener(jobPublisher)

    @Test
    fun `publishes cleanup job with brand token and product id`() {
        val brandToken = Token.generate<BRAND>()
        val productId = 42L.toId<DbBackendProduct>()
        val dbProduct = mockk<DbBackendProduct>()
        every { dbProduct.brandToken } returns brandToken
        every { dbProduct.id } returns productId

        listener.onProductDeleted(mockk<WriteSession>(), dbProduct)

        assertThat(jobPublisher.takePublishedJobs<CleanUpCatalogsOnDeletedProductJob>().single()).isEqualTo(
            CleanUpCatalogsOnDeletedProductJob(
                brandToken = brandToken,
                productIds = listOf(productId),
            ),
        )
    }
}
