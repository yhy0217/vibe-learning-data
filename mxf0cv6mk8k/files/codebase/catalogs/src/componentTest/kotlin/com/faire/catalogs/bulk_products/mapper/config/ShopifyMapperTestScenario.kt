package com.faire.catalogs.bulk_products.mapper.config

import com.faire.common.ResourceReader
import com.faire.scenario.TestScenario
import java.io.InputStream

/**
 * ShopifyMapperTestScenario is a test scenario for the Shopify Linesheet Mapper.
 */
class ShopifyMapperTestScenario(
    val shopifySample: InputStream,
    val shopifyDuplicateProductNamesSample: InputStream,
) : TestScenario {
    /**
     * Factory is a factory for the ShopifyMapperTestScenario.
     */
    object Factory {
        fun create(): ShopifyMapperTestScenario {
            val shopifySample = ResourceReader.readBytes("mapper/shopify_sample.xlsx")
                .inputStream()

            val shopifyDuplicateProductNamesSample =
                ResourceReader.readBytes("mapper/shopify_duplicate_product_names_sample.xlsx")
                    .inputStream()

            return ShopifyMapperTestScenario(
                shopifySample = shopifySample,
                shopifyDuplicateProductNamesSample = shopifyDuplicateProductNamesSample,
            )
        }
    }
}
