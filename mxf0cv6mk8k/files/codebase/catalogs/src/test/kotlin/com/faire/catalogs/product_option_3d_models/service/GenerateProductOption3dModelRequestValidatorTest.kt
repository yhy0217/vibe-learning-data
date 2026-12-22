package com.faire.catalogs.product_option_3d_models.service

import com.faire.api.isBadRequest
import com.faire.catalogs.product_option_3d_models.service.GenerateProductOption3dModelRequestValidator.AT_LEAST_TWO_VIEWS_REQUIRED
import com.faire.catalogs.product_option_3d_models.service.GenerateProductOption3dModelRequestValidator.FRONT_IMAGE_URL_REQUIRED
import com.faire.catalogs.product_option_3d_models.service.GenerateProductOption3dModelRequestValidator.HTTPS_IMAGE_URLS_REQUIRED
import com.faire.catalogs.product_option_3d_models.service.GenerateProductOption3dModelRequestValidator.validate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.catalogs.GenerateProductOption3dModelRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val FRONT_IMAGE_URL = "https://cdn.faire.com/front.jpg"
private const val LEFT_IMAGE_URL = "https://cdn.faire.com/left.jpg"
private const val BACK_IMAGE_URL = "https://cdn.faire.com/back.jpg"
private const val RIGHT_IMAGE_URL = "https://cdn.faire.com/right.jpg"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GenerateProductOption3dModelRequestValidatorTest {
    @Test
    fun `accepts front and back https urls`() {
        val views = validate(
            GenerateProductOption3dModelRequest(
                frontImageUrl = "  $FRONT_IMAGE_URL  ",
                backImageUrl = BACK_IMAGE_URL,
            ),
        )

        with(views) {
            assertThat(frontImageUrl).isEqualTo(FRONT_IMAGE_URL)
            assertThat(leftImageUrl).isNull()
            assertThat(backImageUrl).isEqualTo(BACK_IMAGE_URL)
            assertThat(rightImageUrl).isNull()
        }
    }

    @Test
    fun `accepts all four https views`() {
        val views = validate(
            GenerateProductOption3dModelRequest(
                frontImageUrl = FRONT_IMAGE_URL,
                leftImageUrl = LEFT_IMAGE_URL,
                backImageUrl = BACK_IMAGE_URL,
                rightImageUrl = RIGHT_IMAGE_URL,
            ),
        )

        with(views) {
            assertThat(frontImageUrl).isEqualTo(FRONT_IMAGE_URL)
            assertThat(leftImageUrl).isEqualTo(LEFT_IMAGE_URL)
            assertThat(backImageUrl).isEqualTo(BACK_IMAGE_URL)
            assertThat(rightImageUrl).isEqualTo(RIGHT_IMAGE_URL)
        }
    }

    @Test
    fun `rejects a missing front image url`() {
        assertThatThrownBy {
            validate(
                GenerateProductOption3dModelRequest(
                    backImageUrl = BACK_IMAGE_URL,
                    leftImageUrl = LEFT_IMAGE_URL,
                ),
            )
        }.isBadRequest(FRONT_IMAGE_URL_REQUIRED)
    }

    @Test
    fun `rejects a blank front image url`() {
        assertThatThrownBy {
            validate(
                GenerateProductOption3dModelRequest(
                    frontImageUrl = "   ",
                    backImageUrl = BACK_IMAGE_URL,
                ),
            )
        }.isBadRequest(FRONT_IMAGE_URL_REQUIRED)
    }

    @Test
    fun `rejects a single view`() {
        assertThatThrownBy {
            validate(
                GenerateProductOption3dModelRequest(
                    frontImageUrl = FRONT_IMAGE_URL,
                ),
            )
        }.isBadRequest(AT_LEAST_TWO_VIEWS_REQUIRED)
    }

    @Test
    fun `rejects http image urls`() {
        assertThatThrownBy {
            validate(
                GenerateProductOption3dModelRequest(
                    frontImageUrl = "http://cdn.faire.com/front.jpg",
                    backImageUrl = BACK_IMAGE_URL,
                ),
            )
        }.isBadRequest(HTTPS_IMAGE_URLS_REQUIRED)
    }

    @Test
    fun `rejects urls without a host`() {
        assertThatThrownBy {
            validate(
                GenerateProductOption3dModelRequest(
                    frontImageUrl = "https://",
                    backImageUrl = BACK_IMAGE_URL,
                ),
            )
        }.isBadRequest(HTTPS_IMAGE_URLS_REQUIRED)
    }
}
