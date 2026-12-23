package com.faire.catalog

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SoldOutTreatmentsTest {

  @Test
  fun `classic treatment drops sold-out products`() {
    val tiles = BrandPageSoldOutTreatmentClassic().apply(PRODUCTS)
    assertThat(tiles).hasSize(1)
  }

  @Test
  fun `modern treatment keeps sold-out products`() {
    val tiles = BrandPageSoldOutTreatmentModern().apply(PRODUCTS)
    assertThat(tiles).hasSize(2)
  }

  companion object {
    private val PRODUCTS =
      listOf(Product("p_1", inStock = true), Product("p_2", inStock = false))
  }
}
