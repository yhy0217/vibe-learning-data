package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.products.inventory_signals.service.OptionForecastRefreshedJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES
import com.google.gson.GsonBuilder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_OPTION_TOKEN = "po_option_a"
private const val SECOND_OPTION_TOKEN = "po_option_b"

@TagProductArea(ProductArea.INVENTORY)
internal class OptionForecastRefreshedJobSerializationTest {
    private val gson = GsonBuilder()
        .setFieldNamingPolicy(LOWER_CASE_WITH_UNDERSCORES)
        .create()

    @Test
    fun `deserializes product_option_tokens from the DAG JSON body`() {
        val json = """
            {
              "product_option_tokens": ["$FIRST_OPTION_TOKEN", "$SECOND_OPTION_TOKEN"]
            }
        """.trimIndent()

        val job = gson.fromJson(json, OptionForecastRefreshedJob::class.java)

        assertThat(job.productOptionTokens).containsExactly(FIRST_OPTION_TOKEN, SECOND_OPTION_TOKEN)
    }

    @Test
    fun `deserializes successfully when the DAG body includes an unexpected extra field`() {
        val json = """
            {
              "product_option_tokens": ["$FIRST_OPTION_TOKEN"],
              "forecast_as_of": "2026-08-19"
            }
        """.trimIndent()

        val job = gson.fromJson(json, OptionForecastRefreshedJob::class.java)

        assertThat(job.productOptionTokens).containsExactly(FIRST_OPTION_TOKEN)
    }

    @Test
    fun `deserializes a null element in product_option_tokens without failing the batch`() {
        val json = """
            {
              "product_option_tokens": [null, "$FIRST_OPTION_TOKEN"]
            }
        """.trimIndent()

        val job = gson.fromJson(json, OptionForecastRefreshedJob::class.java)

        assertThat(job.productOptionTokens).containsExactly(null, FIRST_OPTION_TOKEN)
    }

    /**
     * Pins the reason [OptionForecastRefreshedJob.productOptionTokens] is nullable: Gson allocates the
     * class without running its constructor, so a renamed or dropped field arrives as null rather than
     * as the empty list Kotlin's declared type promises.
     */
    @Test
    fun `leaves product_option_tokens null when the DAG renames the field`() {
        val json = """
            {
              "option_tokens": ["$FIRST_OPTION_TOKEN"]
            }
        """.trimIndent()

        val job = gson.fromJson(json, OptionForecastRefreshedJob::class.java)

        assertThat(job.productOptionTokens).isNull()
    }
}
