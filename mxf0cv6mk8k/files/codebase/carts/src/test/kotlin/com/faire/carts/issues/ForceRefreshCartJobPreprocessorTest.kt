package com.faire.carts.issues

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.time.Duration

private const val EARLIEST_ENQUEUED_AT_MILLIS = 1_800_000_000_000L

@TagProductArea(ProductArea.CART)
internal class ForceRefreshCartJobPreprocessorTest {
    private val preprocessor = ForceRefreshCartJobPreprocessor()

    private val cartToken = Token.generate<CART>()
    private val brandCartToken = Token.generate<BRAND_CART>()
    private val otherBrandCartToken = Token.generate<BRAND_CART>()
    private val cartItemToken = Token.generate<CART_ITEM>()
    private val otherCartItemToken = Token.generate<CART_ITEM>()

    @Test
    fun `removes duplicate jobs`() {
        val job = ForceRefreshCartJob(cartToken = cartToken, brandCartToken = brandCartToken)

        assertThat(prepublish(job, job)).containsExactly(job)
    }

    @Test
    fun `a brand cart refresh replaces targeted refreshes for the same brand cart`() {
        val brandCartJob = ForceRefreshCartJob(cartToken = cartToken, brandCartToken = brandCartToken)
        val targetedJob = targetedJob(brandCartToken, cartItemToken)

        assertThat(prepublish(targetedJob, brandCartJob)).containsExactly(brandCartJob)
    }

    @Test
    fun `a cart refresh replaces brand cart and targeted refreshes for the same cart`() {
        val cartJob = ForceRefreshCartJob(cartToken = cartToken)

        assertThat(
            prepublish(
                targetedJob(brandCartToken, cartItemToken),
                ForceRefreshCartJob(cartToken = cartToken, brandCartToken = otherBrandCartToken),
                cartJob,
            ),
        ).containsExactly(cartJob)
    }

    @Test
    fun `targeted refreshes for the same brand cart are combined`() {
        assertThat(
            prepublish(
                targetedJob(brandCartToken, cartItemToken),
                targetedJob(brandCartToken, otherCartItemToken, cartItemToken),
            ),
        ).containsExactly(targetedJob(brandCartToken, cartItemToken, otherCartItemToken))
    }

    @Test
    fun `targeted refreshes become a brand cart refresh above the item cap`() {
        val atCap = List(ForceRefreshCartJobPreprocessor.MAX_TARGETED_REFRESH_CART_ITEMS) { Token.generate<CART_ITEM>() }

        assertThat(prepublish(targetedJob(brandCartToken, *atCap.toTypedArray())).single().cartItemTokens)
            .containsExactlyElementsOf(atCap)
        assertThat(
            prepublish(
                targetedJob(brandCartToken, *atCap.toTypedArray()),
                targetedJob(brandCartToken, Token.generate()),
            ),
        ).containsExactly(ForceRefreshCartJob(cartToken = cartToken, brandCartToken = brandCartToken))
    }

    @Test
    fun `refreshes for different brand carts are kept apart`() {
        val brandCartJob = ForceRefreshCartJob(cartToken = cartToken, brandCartToken = brandCartToken)
        val otherTargetedJob = targetedJob(otherBrandCartToken, cartItemToken)

        assertThat(prepublish(brandCartJob, otherTargetedJob)).containsExactly(brandCartJob, otherTargetedJob)
    }

    @Test
    fun `refreshes for different carts are kept apart`() {
        val cartJob = ForceRefreshCartJob(cartToken = cartToken)
        val otherCartJob = ForceRefreshCartJob(cartToken = Token.generate())

        assertThat(prepublish(cartJob, otherCartJob)).containsExactly(cartJob, otherCartJob)
    }

    @Test
    fun `merged refresh keeps the earliest enqueue time`() {
        val earliest = DateTime(EARLIEST_ENQUEUED_AT_MILLIS)

        assertThat(
            prepublish(
                targetedJob(brandCartToken, cartItemToken).copy(enqueuedAt = earliest.plusSeconds(1)),
                ForceRefreshCartJob(cartToken = cartToken, brandCartToken = brandCartToken, enqueuedAt = earliest),
                targetedJob(brandCartToken, otherCartItemToken),
            ).single().enqueuedAt,
        ).isEqualTo(earliest)
    }

    @Test
    fun `refreshes with different delays are not merged`() {
        val cartJob = JobWithDelay(ForceRefreshCartJob(cartToken = cartToken), Duration.ZERO)
        val delayedTargetedJob = JobWithDelay(targetedJob(brandCartToken, cartItemToken), Duration.ofMinutes(1))

        assertThat(preprocessor.prepublish(listOf(cartJob, delayedTargetedJob))).containsExactly(cartJob, delayedTargetedJob)
    }

    private fun targetedJob(brandCartToken: Token<BRAND_CART>, vararg cartItemTokens: Token<CART_ITEM>): ForceRefreshCartJob = ForceRefreshCartJob(
        cartToken = cartToken,
        brandCartToken = brandCartToken,
        cartItemTokens = cartItemTokens.toList(),
    )

    private fun prepublish(vararg jobs: ForceRefreshCartJob): List<ForceRefreshCartJob> {
        return preprocessor.prepublish(jobs.map { JobWithDelay(it, Duration.ZERO) }).map { it.job }
    }
}
