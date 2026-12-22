package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.products.inventory_signals.service.ForecastDosShadowSampler
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test

private const val INT_MIN_VALUE_HASH_STRING = "polygenelubricants"

private const val SAMPLE_BUCKETS = 10_000
private const val DEFAULT_SAMPLE_RATE = 0.001
private const val LARGE_FIXTURE_SIZE = 100_000
private const val SAMPLE_SHARE_TOLERANCE = 0.0005

@TagProductArea(ProductArea.INVENTORY)
internal class ForecastDosShadowSamplerTest {
    @Test
    fun `sample rate 0_0 excludes every option`() {
        val tokens = List(100) { Token.generate<PRODUCT_OPTION>() }

        assertThat(tokens.count { ForecastDosShadowSampler.isSampled(it.id, 0.0) }).isEqualTo(0)
    }

    @Test
    fun `sample rate 1_0 includes every option`() {
        val tokens = List(100) { Token.generate<PRODUCT_OPTION>() }

        assertThat(tokens).allMatch { ForecastDosShadowSampler.isSampled(it.id, 1.0) }
    }

    @Test
    fun `the same option stays in the sample across repeated calls`() {
        val sampledToken = generateUntilSampled(DEFAULT_SAMPLE_RATE)
        val excludedToken = generateUntilExcluded(DEFAULT_SAMPLE_RATE)

        repeat(5) {
            assertThat(ForecastDosShadowSampler.isSampled(sampledToken.id, DEFAULT_SAMPLE_RATE)).isTrue()
            assertThat(ForecastDosShadowSampler.isSampled(excludedToken.id, DEFAULT_SAMPLE_RATE)).isFalse()
        }
    }

    @Test
    fun `membership is the Java String hashCode floor-mod formula so it survives process restarts`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val expected = token.id.hashCode().mod(SAMPLE_BUCKETS) < (DEFAULT_SAMPLE_RATE * SAMPLE_BUCKETS).toInt()

        assertThat(ForecastDosShadowSampler.isSampled(token.id, DEFAULT_SAMPLE_RATE)).isEqualTo(expected)
    }

    @Test
    fun `at rate 0_001 a large fixture is sampled within tolerance of 0_1 percent`() {
        val tokens = List(LARGE_FIXTURE_SIZE) { Token.generate<PRODUCT_OPTION>() }
        val sampledShare = tokens.count { ForecastDosShadowSampler.isSampled(it.id, DEFAULT_SAMPLE_RATE) }.toDouble() /
            LARGE_FIXTURE_SIZE

        assertThat(sampledShare).isCloseTo(DEFAULT_SAMPLE_RATE, Offset.offset(SAMPLE_SHARE_TOLERANCE))
    }

    @Test
    fun `a negative hashCode including Int MIN_VALUE is bucketed non-negatively and can still be sampled`() {
        assertThat(INT_MIN_VALUE_HASH_STRING.hashCode()).isEqualTo(Int.MIN_VALUE)
        val bucket = INT_MIN_VALUE_HASH_STRING.hashCode().mod(SAMPLE_BUCKETS)

        assertThat(bucket).isGreaterThanOrEqualTo(0)
        assertThat(ForecastDosShadowSampler.isSampled(INT_MIN_VALUE_HASH_STRING, 1.0)).isTrue()
        assertThat(ForecastDosShadowSampler.isSampled(INT_MIN_VALUE_HASH_STRING, 0.0)).isFalse()
        assertThat(
            ForecastDosShadowSampler.isSampled(
                optionTokenId = INT_MIN_VALUE_HASH_STRING,
                sampleRate = (bucket + 1).toDouble() / SAMPLE_BUCKETS,
            ),
        ).isTrue()
        assertThat(
            ForecastDosShadowSampler.isSampled(
                optionTokenId = INT_MIN_VALUE_HASH_STRING,
                sampleRate = bucket.toDouble() / SAMPLE_BUCKETS,
            ),
        ).isFalse()
    }

    @Test
    fun `a sample rate outside 0 to 1 saturates rather than failing the caller`() {
        val tokens = List(100) { Token.generate<PRODUCT_OPTION>() }

        assertThat(tokens.count { ForecastDosShadowSampler.isSampled(it.id, -0.001) }).isEqualTo(0)
        assertThat(tokens).allMatch { ForecastDosShadowSampler.isSampled(it.id, 1.001) }
    }

    private fun generateUntilSampled(sampleRate: Double): Token<PRODUCT_OPTION> {
        repeat(LARGE_FIXTURE_SIZE) {
            val token = Token.generate<PRODUCT_OPTION>()
            if (ForecastDosShadowSampler.isSampled(token.id, sampleRate)) return token
        }
        error("expected to find a sampled token at rate $sampleRate")
    }

    private fun generateUntilExcluded(sampleRate: Double): Token<PRODUCT_OPTION> {
        repeat(LARGE_FIXTURE_SIZE) {
            val token = Token.generate<PRODUCT_OPTION>()
            if (!ForecastDosShadowSampler.isSampled(token.id, sampleRate)) return token
        }
        error("expected to find an excluded token at rate $sampleRate")
    }
}
