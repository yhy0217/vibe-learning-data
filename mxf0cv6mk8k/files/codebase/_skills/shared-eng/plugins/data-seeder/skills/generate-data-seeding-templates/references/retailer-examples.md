# Generate Retailer Template — Examples

## Example 1: Basic US Retailer with NET60

**Input:**

```json
{
  "store_name": "Garden & Home Co.",
  "locale": "USA/ENG",
  "payment_method": "NET60",
  "net_terms_amount": 5000
}
```

**Process:**

1. Extract the retailer schema from `templateSchemas.retailerTemplate` in `$CAPABILITIES_FILE`
2. Fill required fields from that schema, then update:
   - `user.first_name`: "Sarah"
   - `user.last_name`: "Johnson"
   - `user.email_address`: `"garden-home@example.com"`
   - `info.matched_business.name`: "Garden & Home Co."
   - `info.website_url`: `"https://www.prerelease.faire.dev/garden-home"`
   - `paymentTerm`: "NET60"
   - `netTermsAmount`: 5000
3. Keep required schema defaults that the request does not override

**Output:** `data/common/e2e/generate-data/templates/retailer/retailer_1.json`

---

## Example 2: French SEPA Retailer with Subusers

**Input:**

```json
{
  "locale": "FRA/FRE",
  "payment_method": "SEPA",
  "details": { "sepa_limit": 8000, "num_subusers": 2, "num_locations": 3 }
}
```

**Process:**

1. Extract the retailer schema from `templateSchemas.retailerTemplate` in `$CAPABILITIES_FILE`
2. Update:
   - `user.locale_key.country`: "FRA", `user.locale_key.language`: "FRE"
   - `user.first_name`: "Pierre", `user.last_name`: "Dubois"
   - `user.email_address`: `"la-boutique@example.com"`
   - `user.addresses[0].country`: "FRA", `.city`: "Paris"
   - `info.matched_business.name`: "La Boutique Parisienne"
   - `info.country`: "FRA"
   - `paymentTerm`: "SEPA", `SEPACapAmount`: 800000
   - `numAdditionalLocations`: 3, `numAdditionalUsers`: 2
   - `subUserInfo`: 2 entries with `"permissions": ["CHECKOUT"]`

**Output:** `data/sandbox/admin/generate-data/templates/retailer/retailer_2.json`

---

## Example 3: Canadian Insider Retailer

**Input:**

```json
{
  "locale": "CAN/ENG",
  "payment_method": "NET30",
  "net_terms_amount": 6000,
  "insider_status": "ACTIVE",
  "details": { "credit_amount": 200 }
}
```

**Process:**

1. Extract the retailer schema from `templateSchemas.retailerTemplate` in `$CAPABILITIES_FILE`
2. Update:
   - `user.locale_key.country`: "CAN"
   - `user.first_name`: "Michael", `user.last_name`: "Chen"
   - `info.matched_business.name`: "Toronto Home Essentials"
   - `info.country`: "CAN"
   - `paymentTerm`: "NET30", `netTermsAmount`: 6000
   - `faireCreditAmount`: 200
   - `insiderInfo.membershipState`: "ACTIVE"
   - `insiderInfo.membershipBucket`: "INSIDER_ACTIVE_CA"
   - `insiderInfo.requestingCoverage`: true

**Output:** `data/prerelease/pos/generate-data/templates/retailer/retailer_1.json`

---

## Special Configuration Snippets

### Insider status

```json
{
  "insiderInfo": {
    "membershipState": "ACTIVE",
    "membershipBucket": "INSIDER_ACTIVE_US",
    "requestingCoverage": true
  }
}
```

### OWF (Open With Faire)

```json
{
  "owfInfo": {
    "owfStatus": "ACCEPTED",
    "isEligible": true,
    "grantedNetTermsAmount": 5000
  }
}
```

### Subusers

```json
{
  "numAdditionalUsers": 2,
  "subUserInfo": [
    { "permissions": ["CHECKOUT"] },
    { "permissions": ["CHECKOUT"] }
  ]
}
```

### SEPA / French retailer

```json
{
  "user": {
    "locale_key": { "country": "FRA", "language": "FRE" }
  },
  "info": { "country": "FRA" },
  "paymentTerm": "SEPA",
  "SEPACapAmount": 800000
}
```
