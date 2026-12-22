package com.faire.catalogs.product_option_3d_models.service

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.JsonParser
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val FRONT_IMAGE_URL = "https://cdn.faire.com/front.jpg"
private const val LEFT_IMAGE_URL = "https://cdn.faire.com/left.jpg"
private const val BACK_IMAGE_URL = "https://cdn.faire.com/back.jpg"
private const val MODEL_URL = "https://cdn.tripo3d.ai/output/model.glb"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class TripoMultiviewApiTest {
    @Test
    fun `builds view-key json with the required tripo fields`() {
        val json = JsonParser.parseString(
            TripoMultiviewApi.createTaskRequestJson(
                ValidatedGenerateProductOption3dViews(
                    frontImageUrl = FRONT_IMAGE_URL,
                    leftImageUrl = LEFT_IMAGE_URL,
                    backImageUrl = BACK_IMAGE_URL,
                    rightImageUrl = null,
                ),
            ),
        ).asJsonObject

        val inputs = json.getAsJsonArray("inputs")
        assertThat(inputs.size()).isEqualTo(3)
        assertThat(inputs[0].asJsonObject.get("front").asString).isEqualTo(FRONT_IMAGE_URL)
        assertThat(inputs[1].asJsonObject.get("left").asString).isEqualTo(LEFT_IMAGE_URL)
        assertThat(inputs[2].asJsonObject.get("back").asString).isEqualTo(BACK_IMAGE_URL)
        assertThat(json.get("model").asString).isEqualTo(TripoMultiviewApi.MODEL)
        assertThat(json.get("texture").asBoolean).isTrue()
        assertThat(json.get("pbr").asBoolean).isTrue()
        assertThat(json.get("face_limit").asInt).isEqualTo(TripoMultiviewApi.FACE_LIMIT)
    }

    @Test
    fun `parses a create task response`() {
        val taskId = TripoMultiviewApi.parseCreateTaskResponse(
            """{"code":0,"data":{"task_id":"task_abc123"}}""",
        )

        assertThat(taskId).isEqualTo("task_abc123")
    }

    @Test
    fun `throws when create task is missing a task id`() {
        assertThatThrownBy {
            TripoMultiviewApi.parseCreateTaskResponse("""{"code":0,"data":{}}""")
        }.isInstanceOf<TripoGenerationException>()
            .hasMessage("Tripo create task missing task_id")
    }

    @Test
    fun `throws when create task returns a non-zero code`() {
        assertThatThrownBy {
            TripoMultiviewApi.parseCreateTaskResponse("""{"code":1004,"data":{"task_id":"task_abc123"}}""")
        }.isInstanceOf<TripoGenerationException>()
            .hasMessage("Tripo create task failed with code 1004")
    }

    @Test
    fun `parses a successful task result`() {
        val result = TripoMultiviewApi.parseTaskResult(
            """{"code":0,"data":{"status":"success","output":{"model_url":"$MODEL_URL"}}}""",
        )

        assertThat(result).isEqualTo(TripoTaskResult.Success(MODEL_URL))
    }

    @Test
    fun `parses an in-progress task result`() {
        val result = TripoMultiviewApi.parseTaskResult(
            """{"code":0,"data":{"status":"running"}}""",
        )

        assertThat(result).isEqualTo(TripoTaskResult.InProgress)
    }

    @Test
    fun `parses a failed task result`() {
        val result = TripoMultiviewApi.parseTaskResult(
            """{"code":0,"data":{"status":"failed"}}""",
        )

        assertThat(result).isEqualTo(TripoTaskResult.Failed("Tripo task status failed"))
    }

    @Test
    fun `parses success without a model url as failed`() {
        val result = TripoMultiviewApi.parseTaskResult(
            """{"code":0,"data":{"status":"success","output":{}}}""",
        )

        assertThat(result).isEqualTo(TripoTaskResult.Failed("Tripo task missing model_url"))
    }
}
