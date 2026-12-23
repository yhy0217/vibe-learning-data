# Sensitive carriers: catalog and grep recipes

Reference for `backend-authz-response-data`. These are the proto types and fields that carry
payment-instrument or other classified data into responses. Use the list as a starting point for
the nested-proto walk, not as a complete list. Any message not listed here still has to be expanded.

Paths are under `protos/src/main/proto/`.

## Leaf types: payment instrument data

| Message (file)                                                      | Sensitive fields                                                                                                                                                                                             | Tier                                                                                                                     |
| ------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------ |
| `InstrumentLink` (`faire/payments/core_payments/instruments.proto`) | `token`, `userToken` (owner), `displayName`, `billingAddressToken`, and `oneof instrument { card, bankAccount, cheque }`                                                                                     | Confidential. The `oneof` children are below. Processor ids, `fingerprint` and `linkingIpAddress` are already `redacted` |
| `Card`                                                              | `name` (cardholder), `brand`, `displayBrand`, `country`, `expiration`, `lastFour`, `zip`, `issuerName`, `issuerCountry`                                                                                      | Confidential (truncated payment data + PII)                                                                              |
| `BankAccount`                                                       | `name`, `institution`, `suffix`, `accountHolderName`, `zip`. Already `redacted`: `routingNumber`, `accountNumber`, `sortCode`, balances                                                                      | Confidential, or Restricted for the redacted fields                                                                      |
| `Cheque`                                                            | `name`, `institution`, `number`, `amountCents`. Already `redacted`: `routingNumber`, `accountNumber`                                                                                                         | Confidential                                                                                                             |
| `InstrumentLinkInfo`                                                | `token`, `name`, `lastFour`, `descriptor`                                                                                                                                                                    | Confidential                                                                                                             |
| `InstrumentLinkDisplayInfo` (`faire/orders/invoice_summary.proto`)  | `payment` and display fields                                                                                                                                                                                 | Confidential                                                                                                             |
| Flat DTO fields                                                     | `cardBrand`, `cardLastFour`, `creditCardLast4`, `instrumentToken`, `instrumentLinkToken`, `defaultInstrumentToken`, `defaultPaymentInstrumentToken`, `paymentInstrumentToken`, `assignedInstrumentLinkToken` | Confidential. Tokens are a capability (see SKILL.md)                                                                     |

## Carrier types: messages that embed the leaf types

The owner is whose instrument it is. The viewer is anyone else who receives the parent message.

| Carrier field                                                                                                                                                                                                                                                                                                                                        | Embeds                           | Owner of the instrument                                                      |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------- | ---------------------------------------------------------------------------- |
| `Payment.instrumentLink` (deprecated), `Payment.instrumentLinkToken`                                                                                                                                                                                                                                                                                 | `InstrumentLink`, token          | The payer (charge) or payee (payout). **`PaymentWireable` always sets both** |
| `User.instruments[]`, `User.defaultPaymentInstrumentToken` (`faire/users/core_users/user.proto`)                                                                                                                                                                                                                                                     | `InstrumentLink`, token          | That user. **`UserWireable` always sets both**                               |
| `BrandOrder.incomingPayment`                                                                                                                                                                                                                                                                                                                         | `Payment`                        | Retailer (charge)                                                            |
| `BrandOrder.outgoingPayment`, `BrandOrder.payment` (deprecated copy)                                                                                                                                                                                                                                                                                 | `Payment`                        | Brand (payout)                                                               |
| `OrderItem.incomingPayment`                                                                                                                                                                                                                                                                                                                          | `Payment`                        | Retailer, repeated on **every item** of every `BrandOrder`                   |
| `ReturnOrder.clawbackPayment`                                                                                                                                                                                                                                                                                                                        | `Payment`                        | Retailer owner's default instrument                                          |
| `BrandOrderIssueReport.clawbackPayment`, `.refundPayments[]`                                                                                                                                                                                                                                                                                         | `Payment`                        | Brand                                                                        |
| `Order.paymentInstrument` (deprecated), `Order.paymentInstrumentToken`                                                                                                                                                                                                                                                                               | `InstrumentLink`, token          | Retailer. `Order` also nests **every** brand's `BrandOrder` on the order     |
| `Retailer.memberships[]`, `Brand.memberships[]` → `Membership.currentPeriodPayment`                                                                                                                                                                                                                                                                  | `Payment`                        | Account owner's default instrument                                           |
| `InsiderMembershipInformation.currentPeriodPayment`; `InsiderMembershipDetailsResponse.defaultInstrument`, `.currentMembershipPeriodPayment`                                                                                                                                                                                                         | `Payment`, `InstrumentLink`      | Retailer owner                                                               |
| `HCChatBotBrandOrderData.RetailerData.memberships[]`                                                                                                                                                                                                                                                                                                 | `Membership` → `Payment`         | Retailer, inside a **brand**-facing help-center payload                      |
| `InvoiceSummary.payment`, `.instrumentLink`, `.instrumentLinkDisplayInfo`                                                                                                                                                                                                                                                                            | `Payment`, `InstrumentLink`      | Retailer owner                                                               |
| `IdentityVerificationRequest.plaidInstrumentLink` (`indigofair/retailer_idv.proto`)                                                                                                                                                                                                                                                                  | `InstrumentLink`                 | Retailer owner's linked bank                                                 |
| `DraftOrder.cardBrand`, `.cardLastFour` (`indigofair/draft_order_data.proto`)                                                                                                                                                                                                                                                                        | flat                             | Retailer                                                                     |
| `BrandInvoice.instrumentLinkToken`, `BrandCustomer.defaultInstrumentToken`                                                                                                                                                                                                                                                                           | token                            | Retailer, returned to brands                                                 |
| `RetailerStoreDefaultsResponse.defaultPaymentInstrument`, `PurchaseOrder.incomingPayment` / `.outgoingPayment`, `BrandPayoutInformation.instrumentLink`, `GetPaymentPlanExperienceResponse.defaultInstrumentLink`, `UpdatePaymentPlanAssignedInstrumentsResponse.updatedAssignedInstrumentLink`, `FairePayEnrollmentResponse.fairePayInstrumentLink` | `InstrumentLink`, `Payment`      | Varies. Check each one                                                       |
| Response wrappers: `OrdersResponse.users[]`, `BrandOrderDetails.user` / `.retailer`, `BrandOrdersResponse.brandOrders[]`                                                                                                                                                                                                                             | `User`, `Retailer`, `BrandOrder` | Whoever owns the embedded entity                                             |
| `email_renderer/templates/*` (`cardLastFour`, `cardBrand`, `payment`, `incomingPayment`)                                                                                                                                                                                                                                                             | flat, `Payment`                  | The account owner, sent to **every recipient, including CC'd team members**  |

## Other classified leaves (non-payment)

| Field names                                                                                                                              | Tier                                                                                 |
| ---------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| `ssn`, `ssnLastFour`, `taxId(s)`, `taxIdentificationNumber*`, `ein`, `businessEin`, `dateOfBirth`, `ownerDateOfBirth`, `driversLicense*` | Restricted: `redacted`, never to another business                                    |
| `ipAddress`, `rawIpAddress`, `linkingIpAddress`                                                                                          | Confidential PII. Never to another business                                          |
| Order shipping address, store name, contact name / email / phone; brand business name, contact details, return address                   | Confidential PII. Allowed to the involved counterparty on that order or relationship |
| Billing addresses, other saved addresses, PII of team members not on the order                                                           | Confidential PII. Owner and Faire workers only                                       |
| Commission and fee rates, Faire margin, risk or underwriting signals                                                                     | Confidential (Faire financials). The party it is about, and Faire workers            |
| Order contents, quantities, wholesale prices, ship dates, tracking, return / issue status, messages                                      | Internal (non-PII business data). Allowed to the involved brand and retailer         |

## Access helpers to look for on the path

- `RetailerSharedInstrumentAccessChecker.hasAccessToInstrument(session, viewer, instrument)`
  (`backend-retailers-api`): whether a retailer user may see or use an instrument the account owner
  shared.
- `OrderInstrumentVisibilityFilter` / `OrderInstrumentVisibilityRedactor` (`backend-orders`): opt-in
  per endpoint.
- `InvoicePaymentMethodResolver.takeIfVisibleToViewer` (`backend-orders-invoices`): the build-time
  pattern.
- `BrandOrderPaymentRedactionFilter`, `OrderItemPaymentRedactionFilter`,
  `MakerBuybackReturnPaymentRedactionFilter` (`backend-orders/.../wire/response_filters/`): type-scoped
  wire filters.
- `RedactFilter` (`core-http`): applies `(indigofair.data.redacted)` for sessions that are not Faire workers.

## Grep recipes

Run these from the repo root.

```bash
# Forward: open a message definition, then recurse into each message-typed field
rg -n "^\s*message\s+BrandOrder\b" protos/src/main/proto
```

```bash
# Reverse: which messages embed a type? (blast radius of a field added to it)
# Matches labelled fields, oneof arms, unlabelled proto3 fields and map values.
rg -n "^\s*(optional\s+|repeated\s+)?([\w.]+\.)?Payment\s+\w+\s*=|map<[^>]*\bPayment>" protos/src/main/proto
```

```bash
# Which endpoints return a given response type?
rg -n "\):\s*(Response<)?OrdersResponse\b" -g '*Api*.kt' -g '*Action.kt'
```

```bash
# Is a wire filter registered for a type, and does it check ownership?
rg -n "messageTypes\(\).*" -A4 -g '*Filter.kt' backend core carts catalogs | rg "OrderItem|Payment|User|Retailer"
```

```bash
# Who calls toWire() on a payment or user and puts the result in a response?
rg -n "(payment|user|instrumentLink)\w*\.toWire\(" -g '!*Test*.kt'
```
