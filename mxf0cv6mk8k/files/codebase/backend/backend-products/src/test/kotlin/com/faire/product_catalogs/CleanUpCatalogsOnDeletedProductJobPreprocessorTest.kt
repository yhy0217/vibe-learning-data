package com.faire.product_catalogs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.product.DbBackendProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.PRODUCTS_API)
internal class CleanUpCatalogsOnDeletedProductJobPreprocessorTest {
    private val preprocessor = CleanUpCatalogsOnDeletedProductJobPreprocessor()

    @Test
    fun `groups jobs by brand token and concatenates product ids`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val firstProductId = 1L.toId<DbBackendProduct>()
        val secondProductId = 2L.toId<DbBackendProduct>()
        val otherBrandProductId = 3L.toId<DbBackendProduct>()

        val results = preprocessor.prepublish(
            listOf(
                job(brandToken, listOf(firstProductId), Duration.ofMillis(50)),
                job(otherBrandToken, listOf(otherBrandProductId), Duration.ofMillis(10)),
                job(brandToken, listOf(secondProductId), Duration.ofMillis(100)),
            ),
        )

        assertThat(results).containsExactlyInAnyOrder(
            JobWithDelay(
                job = CleanUpCatalogsOnDeletedProductJob(
                    brandToken = brandToken,
                    productIds = listOf(firstProductId, secondProductId),
                ),
                delay = Duration.ZERO,
            ),
            JobWithDelay(
                job = CleanUpCatalogsOnDeletedProductJob(
                    brandToken = otherBrandToken,
                    productIds = listOf(otherBrandProductId),
                ),
                delay = Duration.ZERO,
            ),
        )
    }

    @Test
    fun `returns empty list when given no jobs`() {
        assertThat(preprocessor.prepublish(listOf())).isEmpty()
    }

    private fun job(
        brandToken: Token<BRAND>,
        productIds: List<Id<DbBackendProduct>>,
        delay: Duration,
    ): JobWithDelay<CleanUpCatalogsOnDeletedProductJob> {
        return JobWithDelay(
            job = CleanUpCatalogsOnDeletedProductJob(
                brandToken = brandToken,
                productIds = productIds,
            ),
            delay = delay,
        )
    }
}
