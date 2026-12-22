package com.faire.catalogs.products.actions.shop_integration

import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.InternalProduct
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat

internal fun InternalProduct.assertMatchesInput(
    inputProduct: CreateInternalProduct,
    createTime: Long,
    imageUrls: List<String>,
) {
    // request-set fields
    assertThat(idempotenceToken).isEqualTo(inputProduct.idempotenceToken)
    assertThat(name).isEqualTo(inputProduct.name)
    assertThat(images.map { it.url!!.toHttpUrl().encodedPath })
        .containsExactlyInAnyOrderElementsOf(imageUrls.map { it.toHttpUrl().encodedPath })
    assertThat(lifecycleState).isEqualTo(inputProduct.lifecycleState)
    assertThat(variationMap).isEqualTo(inputProduct.variationMap)

    assertThat(options).hasSize(inputProduct.options.size)

    assertThat(description).isEqualTo(inputProduct.description)

    // auto-populated fields
    assertThat(token).startsWith("p_")
    assertThat(createdAt).isEqualTo(createTime)
    assertThat(updatedAt).isEqualTo(createTime)
}
