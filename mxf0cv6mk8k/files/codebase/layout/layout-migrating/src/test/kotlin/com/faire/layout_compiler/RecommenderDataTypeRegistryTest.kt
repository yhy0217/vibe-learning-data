package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutElement
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RECOMMENDER_CLASS_NAME = "TestRecommender"
private const val PRODUCT_TOKEN = "p_product"
private val OBJECT_FORMAT_JSON = """
    {
      "layout_element": {"token": "$PRODUCT_TOKEN"},
      "recommender_class_name": "$RECOMMENDER_CLASS_NAME"
    }
""".trimIndent()
private val STRING_FORMAT_JSON = """
    {
      "layout_element": "$PRODUCT_TOKEN",
      "recommender_class_name": "$RECOMMENDER_CLASS_NAME"
    }
""".trimIndent()

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataTypeRegistryTest {
    @Test
    fun `delegate adapters are isolated when object Gson initializes first`() {
        assertBothFormatsDeserialize(objectFormatFirst = true)
    }

    @Test
    fun `delegate adapters are isolated when string Gson initializes first`() {
        assertBothFormatsDeserialize(objectFormatFirst = false)
    }

    private fun assertBothFormatsDeserialize(objectFormatFirst: Boolean) {
        val factory = RecommenderDataTypeAdapterFactory(
            RecommenderDataTypeRegistry(
                mapOf(RECOMMENDER_CLASS_NAME to RecommenderData::class),
            ),
        )
        val objectGson = gson(factory, ObjectLayoutElementTypeAdapter)
        val stringGson = gson(factory, StringLayoutElementTypeAdapter)
        val deserializationCases = if (objectFormatFirst) {
            listOf(objectGson to OBJECT_FORMAT_JSON, stringGson to STRING_FORMAT_JSON)
        } else {
            listOf(stringGson to STRING_FORMAT_JSON, objectGson to OBJECT_FORMAT_JSON)
        }

        val results = deserializationCases.map { (gson, json) ->
            gson.fromJson(json, RecommenderData::class.java)
        }

        assertThat(results)
            .allSatisfy { result ->
                assertThat((result as TestRecommenderData).layoutElement.token)
                    .isEqualTo(PRODUCT_TOKEN)
            }
    }

    private fun gson(
        factory: RecommenderDataTypeAdapterFactory,
        layoutElementTypeAdapter: TypeAdapter<LayoutElement>,
    ): Gson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .registerTypeAdapter(RecommenderData::class.java, RecommenderDataTypeAdapter(layoutElementTypeAdapter))
        .registerTypeAdapter(LayoutElement::class.java, layoutElementTypeAdapter)
        .registerTypeAdapterFactory(factory)
        .create()

    private class RecommenderDataTypeAdapter(
        private val layoutElementTypeAdapter: TypeAdapter<LayoutElement>,
    ) : TypeAdapter<RecommenderData>() {
        override fun write(out: JsonWriter, value: RecommenderData) {
            val data = value as TestRecommenderData
            out.beginObject()
            out.name("layout_element")
            layoutElementTypeAdapter.write(out, data.layoutElement)
            out.name("recommender_class_name").value(data.recommenderClassName)
            out.endObject()
        }

        override fun read(input: JsonReader): RecommenderData {
            input.beginObject()
            var layoutElement: LayoutElement? = null
            while (input.hasNext()) {
                when (input.nextName()) {
                    "layout_element" -> layoutElement = layoutElementTypeAdapter.read(input)
                    else -> input.skipValue()
                }
            }
            input.endObject()
            return TestRecommenderData(layoutElement!!)
        }
    }

    private object ObjectLayoutElementTypeAdapter : TypeAdapter<LayoutElement>() {
        override fun write(out: JsonWriter, value: LayoutElement) {
            out.beginObject()
            out.name("token").value(value.token)
            out.endObject()
        }

        override fun read(input: JsonReader): LayoutElement {
            input.beginObject()
            input.nextName()
            val token = input.nextString()
            input.endObject()
            return LayoutElement(token = token)
        }
    }

    private object StringLayoutElementTypeAdapter : TypeAdapter<LayoutElement>() {
        override fun write(out: JsonWriter, value: LayoutElement) {
            out.value(value.token)
        }

        override fun read(input: JsonReader): LayoutElement = LayoutElement(token = input.nextString())
    }

    private data class TestRecommenderData(
        val layoutElement: LayoutElement,
        override val identifier: String? = null,
        override val recommenderClassName: String? = RECOMMENDER_CLASS_NAME,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = null,
    ) : RecommenderData
}
