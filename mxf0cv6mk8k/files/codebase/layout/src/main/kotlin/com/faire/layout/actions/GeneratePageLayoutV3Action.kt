package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.LayoutCalculatorV2JobHandler
import com.faire.layout.LayoutLocaleKeyRetrievalUtil
import com.faire.layout.LayoutService
import com.faire.layout.generation.PriorityLayoutCalculatorV2Job
import com.faire.proto.data.GenerateLayoutElementRequest
import com.faire.proto.data.GenerateLayoutElementResponse
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val NORMAL_REFRESH_WINDOW = 12

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class GeneratePageLayoutV3Action @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val layoutService: LayoutService,
    private val layoutLocaleKeyRetrievalUtil: LayoutLocaleKeyRetrievalUtil,
) : WebAction {

    @Post("/api/v3/layout/generate-page-layout")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.GENERATE_PAGE_LAYOUT])
    @LogRequest
    fun generatePageLayout(
        @RequestBody request: GenerateLayoutElementRequest,
    ): GenerateLayoutElementResponse {
        val identifier = request.identifier ?: throw badRequest("Please specify an identifier")
        val displayPage = request.displayPage ?: throw badRequest("Please specify a displayPage")

        if (request.updateInApi == false) {
            val thresholdHours = if (request.forceUpdate == true) 0 else NORMAL_REFRESH_WINDOW
            val localeKey = layoutLocaleKeyRetrievalUtil.getLocaleKeyFromOwnerUser(identifier.toToken<RETAILER>())
            jobPublisher.publish(
                PriorityLayoutCalculatorV2Job(
                    identifier = identifier,
                    displayPage = displayPage,
                    recommenderClassesToUpdate = request.recommenderClassName,
                    refreshThresholdHours = thresholdHours,
                    localeKey = localeKey,
                ),
            )
        } else {
            layoutService.generatePageLayout(
                displayPage = displayPage,
                identifier = identifier,
                recommenderClassesToRefresh = request.recommenderClassName?.split(
                    LayoutCalculatorV2JobHandler.RECOMMENDER_CLASS_NAME_SEPARATOR,
                )?.toSet(),
            )
        }

        return GenerateLayoutElementResponse()
    }
}
