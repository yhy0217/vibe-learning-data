package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val DELETED_FAIRE_PRODUCT_TOKEN = "p_deleted"
private const val NEW_FAIRE_PRODUCT = "new product"

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class FaireProductIdempotenceTokenResolverTest {
    private val posProductId = 42L.toId<DbPosProduct>()

    @Test
    fun `makes a single create call when skipping is disabled even if the product is deleted`() {
        val deletedFaireProductsSkippedPerCall = mutableListOf<Int>()

        val created = FaireProductIdempotenceTokenResolver.createSkippingDeletedFaireProducts(
            posProductId = posProductId,
            isSkippingDeletedFaireProductsEnabled = false,
            createWithDeletedFaireProductsSkipped = { deletedFaireProductsSkipped ->
                deletedFaireProductsSkippedPerCall += deletedFaireProductsSkipped
                DELETED_FAIRE_PRODUCT_TOKEN
            },
            deletedFaireProductToken = { it },
        )

        assertThat(deletedFaireProductsSkippedPerCall).containsExactly(0)
        assertThat(created).isEqualTo(DELETED_FAIRE_PRODUCT_TOKEN)
    }

    @Test
    fun `stops after five skips and returns the deleted product when every product is deleted`() {
        val deletedFaireProductsSkippedPerCall = mutableListOf<Int>()

        val created = FaireProductIdempotenceTokenResolver.createSkippingDeletedFaireProducts(
            posProductId = posProductId,
            isSkippingDeletedFaireProductsEnabled = true,
            createWithDeletedFaireProductsSkipped = { deletedFaireProductsSkipped ->
                deletedFaireProductsSkippedPerCall += deletedFaireProductsSkipped
                DELETED_FAIRE_PRODUCT_TOKEN
            },
            deletedFaireProductToken = { it },
        )

        assertThat(deletedFaireProductsSkippedPerCall).containsExactly(0, 1, 2, 3, 4, 5)
        assertThat(created).isEqualTo(DELETED_FAIRE_PRODUCT_TOKEN)
    }

    @Test
    fun `makes a single create call when the first product is not deleted`() {
        val deletedFaireProductsSkippedPerCall = mutableListOf<Int>()

        val created = FaireProductIdempotenceTokenResolver.createSkippingDeletedFaireProducts(
            posProductId = posProductId,
            isSkippingDeletedFaireProductsEnabled = true,
            createWithDeletedFaireProductsSkipped = { deletedFaireProductsSkipped ->
                deletedFaireProductsSkippedPerCall += deletedFaireProductsSkipped
                NEW_FAIRE_PRODUCT
            },
            deletedFaireProductToken = { it.takeIf { created -> created == DELETED_FAIRE_PRODUCT_TOKEN } },
        )

        assertThat(deletedFaireProductsSkippedPerCall).containsExactly(0)
        assertThat(created).isEqualTo(NEW_FAIRE_PRODUCT)
    }

    @Test
    fun `returns the new product once it steps past the deleted ones`() {
        val deletedFaireProductsSkippedPerCall = mutableListOf<Int>()

        val created = FaireProductIdempotenceTokenResolver.createSkippingDeletedFaireProducts(
            posProductId = posProductId,
            isSkippingDeletedFaireProductsEnabled = true,
            createWithDeletedFaireProductsSkipped = { deletedFaireProductsSkipped ->
                deletedFaireProductsSkippedPerCall += deletedFaireProductsSkipped
                if (deletedFaireProductsSkipped < 2) DELETED_FAIRE_PRODUCT_TOKEN else NEW_FAIRE_PRODUCT
            },
            deletedFaireProductToken = { it.takeIf { created -> created == DELETED_FAIRE_PRODUCT_TOKEN } },
        )

        assertThat(deletedFaireProductsSkippedPerCall).containsExactly(0, 1, 2)
        assertThat(created).isEqualTo(NEW_FAIRE_PRODUCT)
    }
}
