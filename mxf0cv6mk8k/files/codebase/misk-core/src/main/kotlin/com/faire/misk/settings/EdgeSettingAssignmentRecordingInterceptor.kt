package com.faire.misk.settings

import com.faire.core.observability.metrics.withLabels
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.edge.EdgeSettings.EDGE_EXPERIMENT_BUCKET_PREFIX
import com.faire.misk.settings.metrics.EdgeSettingLabelScope
import com.faire.misk.settings.metrics.EdgeSettingLabelScope.Labels
import com.faire.misk.settings.metrics.EdgeSettingNotRecordedMetric
import com.faire.misk.settings.metrics.EdgeSettingRecordedMetric
import com.faire.settings.AssignmentValue
import com.faire.settings.ExperimentId
import com.faire.settings.MultiServiceSettingRegistry
import com.faire.settings.SettingAssignmentRecorder
import com.faire.settings.Settings
import com.faire.settings.SettingsFrameworkMethods.DEFAULT_BUCKET_NAME
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.EDGE
import com.faire.settings.definitions.maybeGetExperimentIdentifierFromSession
import com.faire.settings.getBaseMetadata
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.scope.ActionScoped
import javax.servlet.http.HttpServletRequest

/**
 * Users should always follow this format in FSL when working with edge experiment settings:
 *  default {
 *   abTest(controlValue = false, treatmentValue = true) {
 *     ...
 *    }
 * }
 */
internal class EdgeSettingAssignmentRecordingInterceptor private constructor(
    private val currentRequest: ActionScoped<HttpServletRequest>,
    private val settingRegistry: MultiServiceSettingRegistry,
    private val sessionDataProvider: SessionDataProvider,
    private val settingAssignmentRecorder: SettingAssignmentRecorder,
    private val settings: Settings,
) : ApplicationInterceptor {

    override fun intercept(chain: Chain): Any {
        try {
            return chain.proceed(chain.args)
        } finally {
            try {
                maybeRecordAssignments()
            } catch (e: Exception) {
                // ignore exceptions so we don't break the request
            }
        }
    }

    private fun maybeRecordAssignments() {
        // don't record if we can't get session data
        val sessionData = sessionDataProvider.get() ?: return

        val request = currentRequest.get()
        for (headerValue in request.getHeaders(HEADER_NAME)) {
            val headerValueParts = headerValue.split(HEADER_VALUE_SEPARATOR)
            if (headerValueParts.size != 2) {
                // ignore malformed header values
                continue
            }

            maybeRecordAssignment(headerValueParts[0], headerValueParts[1], sessionData)
        }
    }

    private fun maybeRecordAssignment(
        settingName: String,
        assignedBucket: String,
        sessionData: SessionData,
    ) {
        withLabels<EdgeSettingLabelScope>(
            listOf(
                Labels.SETTING_NAME withValue settingName,
                Labels.ASSIGNED_BUCKET withValue assignedBucket,
            ),
        ) {
            // don't record if the assigned bucket is blank
            if (assignedBucket.isBlank()) {
                EdgeSettingNotRecordedMetric.increment(
                    EdgeSettingNotRecordedMetric.Labels.REASON withValue EdgeSettingNotRecordedMetric.Reason.BUCKET_IS_BLANK,
                )
                return@withLabels
            }

            // don't record if the setting doesn't exist
            val settingsMetadata = settingRegistry.getBaseMetadata(settingName)
            if (settingsMetadata == null) {
                EdgeSettingNotRecordedMetric.increment(
                    EdgeSettingNotRecordedMetric.Labels.REASON withValue
                        EdgeSettingNotRecordedMetric.Reason.SETTING_DOES_NOT_EXIST,
                )
                return@withLabels
            }

            // don't record if the setting isn't targeting edge
            if (EDGE !in settingsMetadata.serializeToClients) {
                EdgeSettingNotRecordedMetric.increment(
                    EdgeSettingNotRecordedMetric.Labels.REASON withValue EdgeSettingNotRecordedMetric.Reason.NOT_EDGE_SETTING,
                )
                return@withLabels
            }

            val experimentId = settingsMetadata.maybeGetExperimentIdentifierFromSession(sessionData) { ExperimentId.NONE }
            // don't record if we can't get an experiment ID from session
            if (experimentId == ExperimentId.NONE) {
                EdgeSettingNotRecordedMetric.increment(
                    EdgeSettingNotRecordedMetric.Labels.REASON withValue EdgeSettingNotRecordedMetric.Reason.NO_EXPERIMENT_ID,
                )
                return@withLabels
            }

            val bucketPrefix = settings.get(EDGE_EXPERIMENT_BUCKET_PREFIX)

            // this means the setting will have one default segment with multiple client-defined buckets
            val assignmentValue = AssignmentValue(
                bucketName = "$bucketPrefix$assignedBucket",
                experimentName = DEFAULT_BUCKET_NAME,
                skipRecordPreviouslyAssigned = false,
            )
            settingAssignmentRecorder.recordAssignment(
                metadata = settingsMetadata,
                identifier = experimentId,
                assignmentValue = assignmentValue,
                createdAt = null,
                isPretest = false,
            )
            EdgeSettingRecordedMetric.increment()
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val currentRequest: ActionScoped<HttpServletRequest>,
        private val settingRegistry: MultiServiceSettingRegistry,
        private val sessionDataProvider: SessionDataProvider,
        private val settingAssignmentRecorder: SettingAssignmentRecorder,
        private val settings: Settings,
    ) : ApplicationInterceptor.Factory {

        override fun create(action: Action): ApplicationInterceptor {
            return EdgeSettingAssignmentRecordingInterceptor(
                currentRequest = currentRequest,
                settingRegistry = settingRegistry,
                sessionDataProvider = sessionDataProvider,
                settingAssignmentRecorder = settingAssignmentRecorder,
                settings = settings,
            )
        }
    }

    companion object {
        internal const val HEADER_NAME = "X-FAIRE-SETTING-ASSIGNMENT"
        internal const val HEADER_VALUE_SEPARATOR = ";"
    }
}
