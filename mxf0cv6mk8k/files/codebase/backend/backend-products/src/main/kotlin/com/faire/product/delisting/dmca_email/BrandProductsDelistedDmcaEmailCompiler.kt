// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting.dmca_email

import com.faire.brand.BrandQueries
import com.faire.common.fromJson
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProducts
import com.faire.core.email.Email
import com.faire.core.email.EmailContact
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.email.EmailCompilationEvent
import com.faire.email.EmailDataFetch
import com.faire.email.EmailRenderRequest
import com.faire.email.EmailTemplate
import com.faire.email.MultistageOutgoingEmailCompiler
import com.faire.email.OutgoingEmailCompileData
import com.faire.email.OutgoingEmailHibernateDataFetcher
import com.faire.email.OutgoingEmailStandardRequestBuilder
import com.faire.email_renderer.EmailRendererResponse
import com.faire.email_renderer.templates.HeaderAndFooter
import com.faire.email_renderer.templates.RenderBrandProductsDelistedDmcaRequest
import com.faire.email_renderer.templates.RenderBrandProductsDelistedDmcaRequest.Type
import com.faire.localization.ImplicitLocaleStringTranslator
import com.faire.product.delisting.BrandProductsDelistedDmcaEmailData
import com.faire.product.delisting.dmca_email.BrandProductsDelistedDmcaEmailCompiler.DataFetchResult
import com.faire.proto.product_delisting.DelistedProduct
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class BrandProductsDelistedDmcaEmailCompiler @Inject constructor(
    dataFetcher: DataFetcher,
    requestBuilder: RequestBuilder,
) : MultistageOutgoingEmailCompiler<DataFetchResult, RenderBrandProductsDelistedDmcaRequest>(
    dataFetcher = dataFetcher,
    requestBuilder = requestBuilder,
) {
    override fun buildEmail(
        emailBuilder: Email.Builder,
        fetchedData: DataFetchResult,
    ): Email {
        return emailBuilder
            .addTo(fetchedData.recipient)
            .subject(fetchedData.subjectText)
            .build()
    }

    override fun getGrpcCall(
        emailTemplate: EmailTemplate,
    ): GrpcCall<RenderBrandProductsDelistedDmcaRequest, EmailRendererResponse> {
        return grpcEmailRendererClient.renderBrandProductsDelistedDmcaRequest()
    }

    @Singleton
    internal class DataFetcher @Inject constructor(
        @CurrentUser private val stringTranslator: ImplicitLocaleStringTranslator,
        private val wireCache: WireCache,
    ) : OutgoingEmailHibernateDataFetcher<DataFetchResult>() {
        override fun dataFetch(
            outgoingEmailCompileData: OutgoingEmailCompileData,
        ): EmailDataFetch<DataFetchResult> {
            val data = gson.fromJson<BrandProductsDelistedDmcaEmailData>(outgoingEmailCompileData.data!!)

            val productNames = wireCache.getProducts(data.delistedProductTokens.map { it.id })
                .values
                .mapNotNull { it.name }
            if (productNames.isEmpty()) {
                return EmailDataFetch.Skip(
                    event = EmailCompilationEvent.MISSING_DATA,
                    message = "no product names found for delisted products",
                )
            }

            val reportingPartyName = data.reportingPartyName
            if (reportingPartyName == null || reportingPartyName.isEmpty()) {
                return EmailDataFetch.Skip(
                    event = EmailCompilationEvent.MISSING_DATA,
                    message = "no reporting party name provided for DMCA product delisting",
                )
            }

            val emailType = getEmailType(data.delistReason)
            return transactor.callReplicaReadOnly { session ->
                val dbBrand = BrandQueries.findByToken(session, data.brandToken)

                val recipient = dbBrand.getOwnerUser()?.emailContact
                    ?: return@callReplicaReadOnly EmailDataFetch.Skip(
                        event = EmailCompilationEvent.MISSING_CONTACT,
                        message = "email address is not provided",
                    )

                val fetchedData = DataFetchResult(
                    recipient = recipient,
                    subjectText = if (emailType == Type.COPYRIGHT_INFRINGEMENT) {
                        stringTranslator.get("email.copyright_products_delisted.subject")
                    } else {
                        stringTranslator.get("email.trademark_products_delisted.subject")
                    },
                    brandName = dbBrand.name,
                    reportingParty = reportingPartyName,
                    delistedProductNames = productNames,
                    type = emailType,
                )
                EmailDataFetch.Success(fetchedData)
            }
        }

        private fun getEmailType(reason: DelistedProduct.Reason): Type {
            return when (reason) {
                DelistedProduct.Reason.REASON_UNKNOWN,
                DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
                DelistedProduct.Reason.PRICING_VIOLATION,
                -> throw IllegalArgumentException("unsupported delist reason: $reason")
                DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT -> Type.COPYRIGHT_INFRINGEMENT
                DelistedProduct.Reason.TRADEMARK_INFRINGEMENT -> Type.TRADEMARK_INFRINGEMENT
            }
        }
    }

    @Singleton
    internal class RequestBuilder @Inject constructor() :
        OutgoingEmailStandardRequestBuilder<DataFetchResult, RenderBrandProductsDelistedDmcaRequest>() {
        override fun buildRequest(
            outgoingEmailCompileData: OutgoingEmailCompileData,
            viewOnTheWeb: Boolean,
            dataFetchResult: DataFetchResult,
        ): EmailRenderRequest<RenderBrandProductsDelistedDmcaRequest> {
            val urlFactory = urlFactoryBuilder.get()
                .forOutgoingEmail(outgoingEmailCompileData.outgoingEmailToken)
                .build(viewOnTheWeb)

            val renderRequest = RenderBrandProductsDelistedDmcaRequest(
                headerAndFooter = HeaderAndFooter(
                    trackingPixel = urlFactory.emailTrackingPixel().toString(),
                    helpUrl = urlFactory.brandsSupport().toString(),
                    contactUrl = urlFactory.contactUs().toString(),
                ),
                brandName = dataFetchResult.brandName,
                reportingPartyName = dataFetchResult.reportingParty,
                productNames = dataFetchResult.delistedProductNames,
                type = dataFetchResult.type,
                copyrightPageUrl = urlFactory.copyright().toString(),
                brandTermsOfServiceUrl = urlFactory.brandTermsOfService(emailLinkName = null).toString(),
                removedProductsPageUrl = urlFactory.brandPortalDelistedProducts(emailLinkName = null).toString(),
            )

            return EmailRenderRequest.Success(renderRequest)
        }
    }

    internal data class DataFetchResult(
        val recipient: EmailContact,
        val subjectText: String,
        val brandName: String,
        val reportingParty: String,
        val delistedProductNames: List<String>,
        val type: Type,
    )
}
