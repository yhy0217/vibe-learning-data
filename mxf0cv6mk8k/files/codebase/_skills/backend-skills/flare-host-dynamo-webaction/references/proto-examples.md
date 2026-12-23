# Proto examples

## Example: Simple provider (Product Aspects)

```protobuf
syntax = "proto2";

package faire.compass;

option java_package = "com.faire.compass.proto";

import "faire/common/token.proto";

message ProductAspectsRecord {
  optional string token = 1 [(.faire.common.tokenType) = PRODUCT];
  optional string c1Category = 2;
  optional string oneLineSummary = 3;
  map<string, string> aspects = 4;
  optional string version = 5;
}

message CompassPdpProductAspectsRequest {
  repeated string productTokens = 1 [(.faire.common.tokenType) = PRODUCT];
}

message CompassPdpProductAspectsResponse {
  map<string, ProductAspectsRecord> productAspects = 1;
}
```

## Example: Complex provider with nested types and enums (Brands)

```protobuf
syntax = "proto2";

package faire.compass;

option java_package = "com.faire.compass.proto";

import "faire/common/token.proto";
import "faire/geography/iso3166.proto";
import "faire/brand_loyalty/loyalty_program_criteria.proto";

message TopShopMetric {
  optional double score = 1;
  optional double threshold = 2;
  optional indigofair.brand.crm.LoyaltyProgramCriteria.CriteriaState state = 3;
}

message BrandData {
  optional string token = 1 [(.faire.common.tokenType) = BRAND];
  optional string name = 2;
  optional string fullName = 3;
  optional string description = 4;
  optional string mainCategory = 5;
  optional indigofair.iso3166.ISO3166Alpha3 madeInCountry = 6;
  optional indigofair.iso3166.ISO3166Alpha3 shipsFromCountry = 7;
  optional bool isTopShop = 8;
  optional int64 leadTimeDays = 9;
  optional int64 leadTimeDaysLowerBound = 10;
  optional int64 leadTimeDaysUpperBound = 11;
  repeated string values = 12;
  optional double firstOrderMinimumUsd = 13;
  optional double reorderMinimumUsd = 14;
  map<string, TopShopMetric> topShopCriteria = 15;
  optional TopShopMetric topShopCanceledOrderRate = 16;
  optional TopShopMetric topShopLateShipmentRate = 17;
  optional double avgRating = 18;
  optional int64 totalRatings = 19;
  optional bool isFaireSource = 20;
}

message CompassDataLibraryBrandsRequest {
  repeated string brandTokens = 1 [(.faire.common.tokenType) = BRAND];
}

message CompassDataLibraryBrandsResponse {
  map<string, BrandData> brandData = 1;
}
```
