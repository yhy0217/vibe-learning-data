package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class DbCatalogProductOptionPurchasabilityTrackingMarkTest {

    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestWarningAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        TestWarningAppender.reset()
    }

    @Test
    fun `markUnpurchasable updates to a later timestamp`() {
        val lastBecameUnpurchasableAt = DateTime(2026, 1, 1, 0, 0)
        val tracking = DbCatalogProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = lastBecameUnpurchasableAt,
        )

        tracking.markUnpurchasable(lastBecameUnpurchasableAt.plusHours(1))

        assertThat(tracking.lastBecameUnpurchasableAt).isEqualTo(lastBecameUnpurchasableAt.plusHours(1))
    }

    @Test
    fun `markUnpurchasable ignores an older timestamp and logs a warning`() {
        val lastBecameUnpurchasableAt = DateTime(2026, 1, 1, 12, 0)
        val tracking = DbCatalogProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = lastBecameUnpurchasableAt,
        )
        val olderBecameUnpurchasableAt = lastBecameUnpurchasableAt.minusMinutes(5)

        tracking.markUnpurchasable(olderBecameUnpurchasableAt)

        assertThat(tracking.lastBecameUnpurchasableAt).isEqualTo(lastBecameUnpurchasableAt)
        assertThat(
            TestWarningAppender.takeLastMessageContaining(
                "New becameUnpurchasableAt $olderBecameUnpurchasableAt is before lastBecameUnpurchasableAt" +
                    " $lastBecameUnpurchasableAt for $productOptionToken, Ignoring update",
            ),
        ).isNotNull()
    }

    @Test
    fun `markPurchasable sets the timestamp when none exists`() {
        val becameUnpurchasableAt = DateTime(2026, 1, 1, 0, 0)
        val becamePurchasableAt = becameUnpurchasableAt.plusHours(1)
        val tracking = DbCatalogProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = becameUnpurchasableAt,
        )

        tracking.markPurchasable(becamePurchasableAt)

        assertThat(tracking.lastBecamePurchasableAt).isEqualTo(becamePurchasableAt)
    }

    @Test
    fun `markPurchasable ignores an older timestamp and logs a warning`() {
        val lastBecamePurchasableAt = DateTime(2026, 1, 1, 12, 0)
        val tracking = DbCatalogProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = lastBecamePurchasableAt.minusHours(1),
        )
        tracking.markPurchasable(lastBecamePurchasableAt)
        val olderBecamePurchasableAt = lastBecamePurchasableAt.minusMinutes(5)

        tracking.markPurchasable(olderBecamePurchasableAt)

        assertThat(tracking.lastBecamePurchasableAt).isEqualTo(lastBecamePurchasableAt)
        assertThat(
            TestWarningAppender.takeLastMessageContaining(
                "New becamePurchasableAt $olderBecamePurchasableAt is before lastBecamePurchasableAt" +
                    " $lastBecamePurchasableAt for $productOptionToken, Ignoring update",
            ),
        ).isNotNull()
    }
}
