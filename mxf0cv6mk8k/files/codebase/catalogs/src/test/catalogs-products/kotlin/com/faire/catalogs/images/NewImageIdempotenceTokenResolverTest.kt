package com.faire.catalogs.images

import com.faire.catalogs.images.service.NewImageIdempotenceTokenResolver
import com.faire.catalogs.images.service.ProductManagerImageManipulatorActor.NewImageAndIdempotenceToken
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductOptionUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val OPTION_IDEMPOTENCE_TOKEN = "option-idempotence-token"
private const val OTHER_OPTION_IDEMPOTENCE_TOKEN = "other-option-idempotence-token"
private const val PRODUCT_IDEMPOTENCE_TOKEN = "product-idempotence-token"
private const val IMAGE_URL = "https://cdn.shopify.com/image.png"
private const val HUMAN_IDENTIFIER = "New Option"
private const val TAG = "tag"
private const val OTHER_TAG = "other-tag"
private val STABLE_KEY = Regex("[0-9a-f]{32}")
private val IMAGE = Image(url = IMAGE_URL, width = 100, height = 100, sequence = 1, type = Image.Type.PRODUCT, tags = listOf(TAG, OTHER_TAG))

@TagProductArea(ProductArea.PRODUCTS_API)
internal class NewImageIdempotenceTokenResolverTest {
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `the same new option image resolves to the same stable key`() {
        val first = resolve(newOption(OPTION_IDEMPOTENCE_TOKEN))
        val second = resolve(newOption(OPTION_IDEMPOTENCE_TOKEN))

        assertThat(first).isEqualTo(second).matches(STABLE_KEY.toPattern())
    }

    @Test
    fun `new options sharing an image url resolve to different keys`() {
        val first = resolve(newOption(OPTION_IDEMPOTENCE_TOKEN))
        val second = resolve(newOption(OTHER_OPTION_IDEMPOTENCE_TOKEN))

        assertThat(first).isNotEqualTo(second)
    }

    @Test
    fun `the same url twice on one option resolves to different keys`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option, imageIndex = 0)).isNotEqualTo(resolve(option, imageIndex = 1))
    }

    @Test
    fun `the same option on different products resolves to different keys`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option)).isNotEqualTo(resolve(option, productToken = Token.generate()))
    }

    @Test
    fun `a product create uses the product idempotence token as the product scope`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)
        val first = resolve(option, productToken = null, productIdempotenceToken = PRODUCT_IDEMPOTENCE_TOKEN)
        val second = resolve(option, productToken = null, productIdempotenceToken = PRODUCT_IDEMPOTENCE_TOKEN)

        assertThat(first).isEqualTo(second).matches(STABLE_KEY.toPattern())
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    fun `a blank option idempotence token resolves to a random key`(blankToken: String) {
        assertRandomKeys(newOption(blankToken))
    }

    @Test
    fun `an option without an idempotence token resolves to a random key`() {
        assertRandomKeys(newOption(idempotenceToken = null))
    }

    @Test
    fun `an existing option resolves to a random key`() {
        assertRandomKeys(newOption(OPTION_IDEMPOTENCE_TOKEN).copy(token = Token.generate<PRODUCT_OPTION>().id))
    }

    @Test
    fun `the same product level image resolves to the same stable key`() {
        val first = resolve(option = null)
        val second = resolve(option = null)

        assertThat(first).isEqualTo(second).matches(STABLE_KEY.toPattern())
    }

    @Test
    fun `a product level image and a new option image with the same url resolve to different keys`() {
        assertThat(resolve(option = null)).isNotEqualTo(resolve(newOption(OPTION_IDEMPOTENCE_TOKEN)))
    }

    @Test
    fun `the same url twice at product level resolves to different keys`() {
        assertThat(resolve(option = null, imageIndex = 0)).isNotEqualTo(resolve(option = null, imageIndex = 1))
    }

    @Test
    fun `a product level image on a product create without a product idempotence token resolves to a random key`() {
        assertRandomKeys(option = null, productToken = null)
    }

    @Test
    fun `an image with a different sequence resolves to a different key`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option)).isNotEqualTo(resolve(option, image = IMAGE.copy(sequence = 2)))
    }

    @Test
    fun `an image with a different width resolves to a different key`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option)).isNotEqualTo(resolve(option, image = IMAGE.copy(width = 200)))
    }

    @Test
    fun `an image with a different height resolves to a different key`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option)).isNotEqualTo(resolve(option, image = IMAGE.copy(height = 200)))
    }

    @Test
    fun `an image with a different type resolves to a different key`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option)).isNotEqualTo(resolve(option, image = IMAGE.copy(type = Image.Type.HERO)))
    }

    @Test
    fun `an image with different tags resolves to a different key`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option)).isNotEqualTo(resolve(option, image = IMAGE.copy(tags = listOf(TAG))))
    }

    @Test
    fun `an image with the same tags in a different order resolves to the same key`() {
        val option = newOption(OPTION_IDEMPOTENCE_TOKEN)

        assertThat(resolve(option)).isEqualTo(resolve(option, image = IMAGE.copy(tags = listOf(OTHER_TAG, TAG))))
    }

    @Test
    fun `stable tokens disabled resolves to a random key`() {
        val first = resolve(newOption(OPTION_IDEMPOTENCE_TOKEN), stableTokensEnabled = false)
        val second = resolve(newOption(OPTION_IDEMPOTENCE_TOKEN), stableTokensEnabled = false)

        assertThat(first).isNotEqualTo(second).doesNotMatch(STABLE_KEY.toPattern())
    }

    @Test
    fun `repeated tokens across owners are randomized and unique tokens are kept`() {
        val repeated = newImage("repeated-token")
        val unique = newImage("unique-token")

        val result = NewImageIdempotenceTokenResolver.withRepeatedTokensRandomized(
            mapOf("first" to listOf(repeated, unique), "second" to listOf(repeated)),
        )

        assertThat(result.getValue("first").last()).isEqualTo(unique)
        assertThat(result.values.flatten().map { it.idempotenceToken }).doesNotHaveDuplicates()
            .doesNotContain(repeated.idempotenceToken)
    }

    @Test
    fun `a product create without a product idempotence token resolves to a random key`() {
        assertRandomKeys(newOption(OPTION_IDEMPOTENCE_TOKEN), productToken = null)
    }

    private fun assertRandomKeys(option: BrandProductOptionUpdate?, productToken: Token<PRODUCT>? = this.productToken) {
        val first = resolve(option, productToken = productToken)
        val second = resolve(option, productToken = productToken)

        assertThat(first).isNotEqualTo(second).doesNotMatch(STABLE_KEY.toPattern())
    }

    private fun resolve(
        option: BrandProductOptionUpdate?,
        productToken: Token<PRODUCT>? = this.productToken,
        productIdempotenceToken: String? = null,
        imageIndex: Int = 0,
        image: Image = IMAGE,
        stableTokensEnabled: Boolean = true,
    ): String {
        return NewImageIdempotenceTokenResolver.resolve(
            stableTokensEnabled = stableTokensEnabled,
            productToken = productToken,
            productIdempotenceToken = productIdempotenceToken,
            option = option,
            imageIndex = imageIndex,
            image = image,
        )
    }

    private fun newImage(idempotenceToken: String): NewImageAndIdempotenceToken {
        return NewImageAndIdempotenceToken(IMAGE, HUMAN_IDENTIFIER, idempotenceToken)
    }

    private fun newOption(idempotenceToken: String?): BrandProductOptionUpdate {
        return BrandProductOptionUpdate(idempotenceToken = idempotenceToken)
    }
}
