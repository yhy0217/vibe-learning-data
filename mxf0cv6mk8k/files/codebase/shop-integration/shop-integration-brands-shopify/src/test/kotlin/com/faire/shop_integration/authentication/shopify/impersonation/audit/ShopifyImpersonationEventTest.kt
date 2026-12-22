package com.faire.shop_integration.authentication.shopify.impersonation.audit

import com.faire.common.registerTypeAdapter
import com.faire.core.cache.FakeWireAdapter
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.gson.adapters.InstantISO8601TypeAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.writemode.WriteMode
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val SID = "session-id"
private const val ACTOR_TOKEN = "u_actor"
private const val BRAND_TOKEN = "b_brand"
private const val POS_LINK_ID = "pos-link-id"
private const val JTI = "jwt-id"
private const val DETAIL = "POST /api/products"
private const val OUTCOME = "ALLOWED"
private val OCCURRED_AT = Instant.parse("2026-08-13T17:00:00Z")

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationEventTest {
    private val gson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .registerTypeAdapter(InstantISO8601TypeAdapter())
        .create()

    @Test
    fun `serializes every EDD field with snake_case keys`() {
        val event = ShopifyImpersonationEvent(
            sid = SID,
            eventType = ShopifyImpersonationEventProto.EventType.WRITE_RESULT,
            writeMode = WriteMode.WRITE_MODE_RO,
            actorToken = ACTOR_TOKEN,
            brandToken = BRAND_TOKEN,
            posLinkId = POS_LINK_ID,
            jti = JTI,
            detail = DETAIL,
            outcome = OUTCOME,
            occurredAt = OCCURRED_AT,
        )

        val json = JsonParser.parseString(gson.toJson(event)).asJsonObject
        with(json) {
            assertThat(keySet()).containsExactlyInAnyOrder(
                "sid",
                "event_type",
                "write_mode",
                "actor_token",
                "brand_token",
                "pos_link_id",
                "jti",
                "detail",
                "outcome",
                "occurred_at",
            )
            assertThat(get("sid").asString).isEqualTo(SID)
            assertThat(get("event_type").asString).isEqualTo("WRITE_RESULT")
            assertThat(get("write_mode").asString).isEqualTo("WRITE_MODE_RO")
            assertThat(get("actor_token").asString).isEqualTo(ACTOR_TOKEN)
            assertThat(get("brand_token").asString).isEqualTo(BRAND_TOKEN)
            assertThat(get("pos_link_id").asString).isEqualTo(POS_LINK_ID)
            assertThat(get("jti").asString).isEqualTo(JTI)
            assertThat(get("detail").asString).isEqualTo(DETAIL)
            assertThat(get("outcome").asString).isEqualTo(OUTCOME)
            assertThat(get("occurred_at").asString).isEqualTo(OCCURRED_AT.toString())
        }
    }

    @Test
    fun `toWire maps fields onto the proto with occurred_at in epoch millis`() {
        val event = ShopifyImpersonationEvent(
            sid = SID,
            eventType = ShopifyImpersonationEventProto.EventType.WRITE_RESULT,
            writeMode = WriteMode.WRITE_MODE_RO,
            actorToken = ACTOR_TOKEN,
            brandToken = BRAND_TOKEN,
            posLinkId = POS_LINK_ID,
            jti = JTI,
            detail = DETAIL,
            outcome = OUTCOME,
            occurredAt = OCCURRED_AT,
        )

        assertThat(FakeWireAdapter.toWire(event)).isEqualTo(
            ShopifyImpersonationEventProto(
                sid = SID,
                event_type = ShopifyImpersonationEventProto.EventType.WRITE_RESULT,
                write_mode = WriteMode.WRITE_MODE_RO,
                actor_token = ACTOR_TOKEN,
                brand_token = BRAND_TOKEN,
                pos_link_id = POS_LINK_ID,
                jti = JTI,
                detail = DETAIL,
                outcome = OUTCOME,
                occurred_at = OCCURRED_AT.toEpochMilli(),
            ),
        )
    }

    @Test
    fun `omits optional fields instead of emitting the string null`() {
        val event = ShopifyImpersonationEvent(
            sid = SID,
            eventType = ShopifyImpersonationEventProto.EventType.END,
            writeMode = WriteMode.WRITE_MODE_RO,
            actorToken = ACTOR_TOKEN,
            brandToken = BRAND_TOKEN,
            jti = JTI,
            outcome = OUTCOME,
            occurredAt = OCCURRED_AT,
        )

        val serialized = gson.toJson(event)
        val json = JsonParser.parseString(serialized).asJsonObject
        with(json) {
            assertThat(has("pos_link_id")).isFalse()
            assertThat(has("detail")).isFalse()
        }
        assertThat(serialized).doesNotContain("\"null\"")
    }

    @Test
    fun `stream name is environment-prefixed outside production`() {
        val deliveryStreamName = DeliveryStreamName.withProduction(
            KinesisFirehoseClient.SHOPIFY_IMPERSONATION_EVENTS,
        )

        assertThat(deliveryStreamName.getDeliveryStreamName(RealEnv.create(Env.STAGING2, Env.PRERELEASE)))
            .isEqualTo("prerelease-shopify_impersonation_events")
        assertThat(deliveryStreamName.getDeliveryStreamName(RealEnv.create(Env.PRODUCTION)))
            .isEqualTo("production-shopify_impersonation_events")
    }
}
