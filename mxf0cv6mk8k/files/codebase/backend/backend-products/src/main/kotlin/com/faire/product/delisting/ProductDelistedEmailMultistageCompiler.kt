// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.brand.BrandQueries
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
import com.faire.email_renderer.templates.RenderBrandProductsDelistedRequest
import com.faire.localization.ImplicitLocaleStringTranslator
import com.faire.product.delisting.ProductDelistedEmailMultistageCompiler.ProductDelistedFetchedData
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class ProductDelistedEmailMultistageCompiler @Inject constructor(
    dataFetcher: DataFetcher,
    requestBuilder: RequestBuilder,
) : MultistageOutgoingEmailCompiler<ProductDelistedFetchedData, RenderBrandProductsDelistedRequest>(
    dataFetcher = dataFetcher,
    requestBuilder = requestBuilder,
) {
    override fun buildEmail(
        emailBuilder: Email.Builder,
        fetchedData: ProductDelistedFetchedData,
    ): Email {
        return emailBuilder
            .addTo(fetchedData.recipient)
            .subject(fetchedData.subjectText)
            .build()
    }

    override fun getGrpcCall(
        emailTemplate: EmailTemplate,
    ): GrpcCall<RenderBrandProductsDelistedRequest, EmailRendererResponse> {
        return grpcEmailRendererClient.renderBrandProductsDelistedRequest()
    }

    @Singleton
    internal class DataFetcher @Inject constructor(
        @CurrentUser private val stringTranslator: ImplicitLocaleStringTranslator,
    ) : OutgoingEmailHibernateDataFetcher<ProductDelistedFetchedData>() {
        override fun dataFetch(
            outgoingEmailCompileData: OutgoingEmailCompileData,
        ): EmailDataFetch<ProductDelistedFetchedData> {
            val brandToken = outgoingEmailCompileData.brandToken!!

            return transactor.callReplicaReadOnly { session ->
                val dbBrand = BrandQueries.findByToken(session, brandToken)

                val recipientEmailAddress = dbBrand.getOwnerUser()?.emailAddress
                    ?: return@callReplicaReadOnly EmailDataFetch.Skip(
                        event = EmailCompilationEvent.MISSING_CONTACT,
                        message = "email address is not provided",
                    )

                // if no firstName exists, the email won't be addressed personally
                val brandFirstName = dbBrand.getOwnerUser()?.firstName ?: ""

                val fetchedData = ProductDelistedFetchedData(
                    recipient = EmailContact.create(brandFirstName, recipientEmailAddress),
                    firstName = brandFirstName,
                    previewText = stringTranslator.get("emails.brand_products_delisted.preview"),
                    subjectText = stringTranslator.get("emails.brand_products_delisted_v2.subject"),
                )
                EmailDataFetch.Success(fetchedData)
            }
        }
    }

    @Singleton
    internal class RequestBuilder @Inject constructor() :
        OutgoingEmailStandardRequestBuilder<
            ProductDelistedFetchedData,
            RenderBrandProductsDelistedRequest,
            >() {
        override fun buildRequest(
            outgoingEmailCompileData: OutgoingEmailCompileData,
            viewOnTheWeb: Boolean,
            dataFetchResult: ProductDelistedFetchedData,
        ): EmailRenderRequest<RenderBrandProductsDelistedRequest> {
            val urlFactory = urlFactoryBuilder.get()
                .forOutgoingEmail(outgoingEmailCompileData.outgoingEmailToken)
                .build(viewOnTheWeb)

            val renderRequest = RenderBrandProductsDelistedRequest(
                headerAndFooter = HeaderAndFooter(
                    trackingPixel = urlFactory.emailTrackingPixel().toString(),
                    helpUrl = urlFactory.brandsSupport().toString(),
                    contactUrl = urlFactory.contactUs().toString(),
                ),
                firstName = dataFetchResult.firstName,
                previewText = dataFetchResult.previewText,
                subjectText = dataFetchResult.subjectText,
                removedProductsPageUrl = urlFactory.brandPortalDelistedProducts(
                    emailLinkName = "delisted_products_page",
                ).toString(),
                faireTermsOfServiceUrl = urlFactory.brandTermsOfService(
                    emailLinkName = "brand_terms_of_service",
                ).toString(),
            )

            return EmailRenderRequest.Success(renderRequest)
        }
    }

    internal data class ProductDelistedFetchedData(
        val recipient: EmailContact,
        val firstName: String,
        val previewText: String,
        val subjectText: String,
    )
}
