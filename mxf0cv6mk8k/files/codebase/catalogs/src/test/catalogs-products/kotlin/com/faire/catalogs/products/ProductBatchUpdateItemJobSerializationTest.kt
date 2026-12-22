package com.faire.catalogs.products

import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.service.ProductUpdateConverter.toValidatedProductUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ConfigVars
import com.faire.core.env.FakeConfigVars
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.google.gson.Gson
import com.google.inject.Guice
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val LEGACY_JOB_PAYLOAD = """
    {
      "batch_operation_token": {"token_type": "BATCH_OPERATION", "id": "bat_abc123"},
      "validated_product_update": {
        "token": {"token_type": "PRODUCT", "id": "p_abc123"},
        "options": [],
        "name": "Updated name",
        "patch_name": true,
        "patch_description": false,
        "patch_made_in_country": false,
        "patch_taxonomy_type_token": false,
        "patch_maker_best_seller": false,
        "patch_unit_multiplier": false,
        "patch_allow_sales_when_out_of_stock": false,
        "patch_min_order_quantity": false,
        "patch_preorderable": false,
        "patch_expected_ship_date": false,
        "patch_expected_ship_window_days": false,
        "patch_order_by_date": false,
        "patch_product_information": false,
        "attribute_values": [],
        "patch_attribute_values": false,
        "patch_variation_attribute_values": false,
        "images": [],
        "patch_images": false,
        "patch_per_style_min_order_quantity": false,
        "product_tags": [],
        "patch_product_tags": false,
        "customizations": [],
        "patch_customizations": false,
        "patch_lead_time_config": false
      }
    }
""".trimIndent()

@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateItemJobSerializationTest {
    private val gson = Guice.createInjector(
        BaseGsonTypeAdapterModule(),
        { it.bind(ConfigVars::class.java).toInstance(FakeConfigVars()) },
    ).getInstance(Gson::class.java)

    @Test
    fun `a queued job from before the geo patch deserializes without opting in`() {
        val restored = gson.fromJson(LEGACY_JOB_PAYLOAD, ProductBatchUpdateItemJob::class.java)

        assertThat(restored.batchOperationToken.id).isEqualTo("bat_abc123")
        with(restored.validatedProductUpdate) {
            assertThat(token.id).isEqualTo("p_abc123")
            assertThat(geoRestrictions).isEmpty()
            assertThat(patchGeoRestrictions).isFalse()
            assertThat(name).isEqualTo("Updated name")
            assertThat(patchName).isTrue()
        }
    }

    @Test
    fun `a queued geo patch preserves the list and flag`() {
        val restriction = GeoConstraint(country = ISO3166Alpha3.USA, stateOrProvince = StateOrProvince.USA_CA)
        val job = jobFor(ProductUpdate(geoRestrictions = listOf(restriction), patchGeoRestrictions = true))

        val restored = gson.fromJson(gson.toJson(job), ProductBatchUpdateItemJob::class.java)

        with(restored.validatedProductUpdate) {
            assertThat(geoRestrictions).containsExactly(restriction)
            assertThat(patchGeoRestrictions).isTrue()
        }
    }

    @Test
    fun `job descriptions omit the contents of the patch`() {
        val name = "Updated name"
        val job = jobFor(ProductUpdate(patchName = true, name = name))

        assertThat(job.description()).doesNotContain(name)
    }

    private fun jobFor(update: ProductUpdate): ProductBatchUpdateItemJob {
        return ProductBatchUpdateItemJob(
            batchOperationToken = Token.generate<BATCH_OPERATION>(),
            validatedProductUpdate = update.toValidatedProductUpdate(productToken = Token.generate<PRODUCT>()),
            localeKey = null,
            productCreationSource = null,
        )
    }
}
