package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsJob
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.admin.RecomputeBrandInventorySignalsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.INVENTORY)
@OpenForTesting
internal class AdminRecomputeBrandInventorySignalsAction @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : WebAction {

    @Post("/api/catalogs/admin/brand/{brand_token}/inventory-signals/recompute")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @TagProductArea(ProductArea.INVENTORY)
    @DoNotLogRequest
    fun recomputeBrandInventorySignals(
        @PathParam("brand_token") brandToken: String,
    ): RecomputeBrandInventorySignalsResponse {
        val validatedBrandToken = brandToken.toToken<BRAND>()

        // Validate the brand exists before publishing the job
        transactor.callPrimaryReadOnly { session ->
            BrandQueries.findByToken(session, validatedBrandToken)
        }

        jobPublisher.publish(RecomputeBrandInventorySignalsJob(validatedBrandToken))
        return RecomputeBrandInventorySignalsResponse()
    }
}
