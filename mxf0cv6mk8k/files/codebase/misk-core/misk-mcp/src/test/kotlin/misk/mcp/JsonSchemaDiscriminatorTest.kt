package misk.mcp

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AWS_INFRA)
internal class JsonSchemaDiscriminatorTest {
    @Serializable
    private sealed interface Selection

    @Serializable
    @SerialName("named")
    private data class NamedSelection(val name: String, val alias: String?, val enabled: Boolean = true) : Selection

    @Serializable
    @SerialName("empty")
    private data object EmptySelection : Selection

    @Test
    fun `polymorphic object variants require the discriminator and nonoptional fields`() {
        val schema = generateJsonSchema<Selection>()
        val requiredByDiscriminator = schema.getValue("oneOf").jsonArray.associate { variant ->
            val variantSchema = variant.jsonObject
            val properties = variantSchema.getValue("properties").jsonObject
            val discriminator = properties.getValue("type").jsonObject.getValue("const").jsonPrimitive.content
            discriminator to variantSchema.getValue("required").jsonArray.map { it.jsonPrimitive.content }
        }

        assertThat(requiredByDiscriminator).isEqualTo(
            mapOf(
                "named" to listOf("type", "name"),
                "empty" to listOf("type"),
            ),
        )
    }
}
