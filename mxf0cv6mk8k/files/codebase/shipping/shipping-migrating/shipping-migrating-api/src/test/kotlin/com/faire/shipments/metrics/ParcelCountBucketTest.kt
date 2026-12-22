package com.faire.shipments.metrics

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ParcelCountBucketTest {
    @Test
    fun `from maps parcel counts to bounded buckets`() {
        assertThat(ParcelCountBucket.from(0)).isEqualTo(ParcelCountBucket.ZERO)
        assertThat(ParcelCountBucket.from(-1)).isEqualTo(ParcelCountBucket.ZERO)
        assertThat(ParcelCountBucket.from(1)).isEqualTo(ParcelCountBucket.ONE)
        assertThat(ParcelCountBucket.from(2)).isEqualTo(ParcelCountBucket.TWO_TO_SIX)
        assertThat(ParcelCountBucket.from(6)).isEqualTo(ParcelCountBucket.TWO_TO_SIX)
        assertThat(ParcelCountBucket.from(7)).isEqualTo(ParcelCountBucket.SEVEN_TO_ELEVEN)
        assertThat(ParcelCountBucket.from(11)).isEqualTo(ParcelCountBucket.SEVEN_TO_ELEVEN)
        assertThat(ParcelCountBucket.from(12)).isEqualTo(ParcelCountBucket.TWELVE_TO_FIFTEEN)
        assertThat(ParcelCountBucket.from(15)).isEqualTo(ParcelCountBucket.TWELVE_TO_FIFTEEN)
        assertThat(ParcelCountBucket.from(16)).isEqualTo(ParcelCountBucket.SIXTEEN_PLUS)
        assertThat(ParcelCountBucket.from(100)).isEqualTo(ParcelCountBucket.SIXTEEN_PLUS)
    }
}
