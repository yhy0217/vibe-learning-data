@BPIS-16 @BPIS-18 @BPIS-21 @BPIS-25 @BPIS-26
Feature: Rollout gating and control behavior
  As Faire
  I want infinite scroll behind a dedicated setting so we can compare against Show More

  @BPIS-18-1
  Scenario: Bottom carousels are not also rendered below the grid
    Given I am a logged-in retailer
    And Brand Page infinite scroll is enabled
    When I view the brand product grid
    Then each bottom recommendation carousel appears at most once in the feed
    And the same carousels are not also rendered in a below-grid stack

  @BPIS-16-1
  Scenario: Infinite scroll does not run when the SDUI grid is off
    Given I am a logged-in retailer
    And the SDUI brand grid is disabled
    When I view the brand product grid
    Then infinite-scroll treatment is not applied

  @BPIS-21-1
  Scenario: Collections keep existing pagination
    Given I am a logged-in retailer
    And Brand Page infinite scroll is enabled
    When I open a brand collection
    Then the collection uses existing pagination
    And it does not auto-append SDUI feed pages

  @BPIS-21-2
  Scenario: Reorder keeps existing pagination
    Given I am a logged-in retailer
    And Brand Page infinite scroll is enabled
    When I open brand reorder
    Then reorder uses existing pagination
    And it does not auto-append SDUI feed pages

  @BPIS-25-1
  Scenario: Treatment advertises automatic page fetch
    Given I am a logged-in retailer
    And Brand Page infinite scroll is enabled
    When the brand grid shell is returned
    Then clients load subsequent pages automatically on scroll

  @BPIS-26-1
  Scenario: Page 1 ranking matches control for the same query
    Given I am a logged-in retailer
    And the same brand, query, and filters
    When page 1 product tiles are shown in treatment
    Then their ranking matches the control grid for that query

@BPIS-2 @BPIS-19 @BPIS-20
Feature: Brand Page infinite product feed
  As a logged-in retailer
  I want the brand catalog to keep loading as I scroll
  So that I can browse the full brand without tapping Show more

  Background:
    Given I am a logged-in retailer
    And Brand Page infinite scroll is enabled
    And I am on a brand page whose catalog has more than 60 products

  @BPIS-2-1
  Scenario: Each loaded page contains at most 60 products
    When a subsequent catalog page is requested
    Then at most 60 product tiles are added
    And the catalog cannot be paged past 10,000 results

  @BPIS-19-1
  Scenario: Changing filters resets the feed to page 1
    Given two catalog pages are already loaded
    When I apply a product filter
    Then only the first page of the filtered catalog is shown
    And previously appended unfiltered tiles are gone

  @BPIS-19-2
  Scenario: Changing sort resets the feed to page 1
    Given two catalog pages are already loaded
    When I change product sort
    Then only the first page of the resorted catalog is shown

  @BPIS-19-3
  Scenario: Changing category navigation resets the feed to page 1
    Given two catalog pages are already loaded
    When I select a different category in brand navigation
    Then only the first page of that category is shown

  @BPIS-20-1
  Scenario: Loading stops at the last available page
    Given the catalog total is capped at 10,000 results
    When the last available page has been appended
    Then no further catalog pages are requested
    And Return to top is available

  @BPIS-20-2
  Scenario: A single-page catalog does not auto-load
    Given the brand catalog has 60 or fewer products
    When the product grid finishes loading
    Then no subsequent catalog page is requested
    And I do not see a "Show more" button

@BPIS-13 @BPIS-24
Feature: Feed analytics and experiment assignment
  As Faire
  I want impression positions and experiment assignment to stay comparable to today's grid

  Background:
    Given I am a logged-in retailer
    And Brand Page infinite scroll is enabled

  @BPIS-13-1
  Scenario: Impression positions restart on each page
    When product tiles on page 2 are impressed
    Then their positions start at 1 rather than continuing from page 1

  @BPIS-13-2
  Scenario: Carousel tiles keep positions within their carousel
    Given a Brands You May Like carousel is interleaved in the feed
    When those brand tiles are impressed
    Then their positions start at 1 within the carousel, separate from the product grid's positions

  @BPIS-24-1
  Scenario: Infinite scroll experiment is assigned on the 60th product tile
    Given the SDUI brand grid is enabled
    And the client is not mobile web
    And the client loads the grid in pages of any size
    When the page holding the 60th product tile renders
    Then the Brand Page infinite scroll experiment is assigned on the 60th product tile
    And no other tile assigns it

  @BPIS-24-3
  Scenario: Infinite scroll experiment is assigned on the 20th product tile on mobile web
    Given the SDUI brand grid is enabled
    And the client is mobile web
    When the page holding the 20th product tile renders
    Then the Brand Page infinite scroll experiment is assigned on the 20th product tile
    And no other tile assigns it

  @BPIS-24-2
  Scenario: Small catalogs are not assigned to the infinite scroll experiment
    Given the SDUI brand grid is enabled
    And the brand has fewer product tiles than the assignment tile's position (20 on mobile web, 60 elsewhere)
    When every product tile renders
    Then the Brand Page infinite scroll experiment is not assigned

@BPIS-3 @BPIS-4 @BPIS-6 @BPIS-7 @BPIS-18 @BPIS-22 @BPIS-27 @BPIS-28 @BPIS-29 @BPIS-30 @BPIS-31 @BPIS-32 @BPIS-35
Feature: Recommendation carousels interleaved in the brand grid
  As a logged-in retailer
  I want recommendation carousels inside the product feed
  So that I can discover related brands and products before I reach the end of the catalog

  Background:
    Given I am a logged-in retailer
    And Brand Page infinite scroll is enabled
    And the brand has the current set of bottom recommendation carousels

  @BPIS-3-1 @smoke
  Scenario: Faire Source takes tile 60 and the other carousels follow at 90, 120, and 150
    Given the brand catalog has at least 150 products
    And the Faire Source mini-shop and at least three bottom recommendation carousels are eligible
    And the viewport shows 2, 5, or 6 columns
    When I scroll through the first 150 product tiles
    Then the Faire Source mini-shop carousel appears after product tile 60
    And the first recommendation carousel appears after product tile 90
    And the second recommendation carousel appears after product tile 120
    And the third recommendation carousel appears after product tile 150
    And carousel order matches today's below-grid order

  @BPIS-3-2
  Scenario: There is no fifth interleaved carousel
    Given the brand catalog has at least 150 products
    And the Faire Source mini-shop and at least three bottom recommendation carousels are eligible
    When I scroll through the product feed
    Then at most four carousels appear in the feed, counting the Faire Source mini-shop
    And a fifth carousel is not inserted

  @BPIS-4-1
  Scenario: Remaining carousels collapse when two full rows will not fit
    Given the next carousel insertion would leave fewer than two full product-grid rows at a viewport's backend-emitted column count
    When the feed is laid out
    Then that viewport shows the remaining carousels as consecutive full-width stacked carousels after the remaining product tiles
    And carousel order matches today's below-grid order
    And empty row gaps are not left before a carousel
    And the remaining carousels are not merged into one combined carousel

  @BPIS-4-4
  Scenario: Carousels start on a full row at every viewport
    Given a viewport's backend-emitted column count does not divide a carousel insertion point
    When the feed is laid out
    Then that viewport places the carousel after the next full row of product tiles
    And no partly filled row of product tiles appears directly before a carousel

  @BPIS-4-3
  Scenario: Page 1 of a large catalog does not render recommendation carousels
    Given the brand catalog has enough products that two full rows fit before tile 60 at every viewport
    When page 1 of the product grid finishes loading
    Then page 1 contains product tiles and no recommendation carousels

  @BPIS-6-1
  Scenario: Filtered grids still show carousels
    Given I have applied a product filter that still has results
    When I scroll the filtered grid far enough to hit an insertion point
    Then recommendation carousels still appear in the feed

  @BPIS-6-2
  Scenario: Searched grids still show carousels
    Given I have searched within the brand and there are product results
    When I scroll the search results far enough to hit an insertion point
    Then recommendation carousels still appear in the feed

  @BPIS-35-1
  Scenario: The Preorder tab shows no carousels
    Given I have opened the Preorder tab
    When I scroll to the end of the preorder products
    Then no recommendation carousels appear in the feed

  @BPIS-7-1
  Scenario: A short catalog still surfaces carousels
    Given the brand has fewer than 60 products
    And bottom recommendation carousels are eligible
    When the product grid finishes loading
    Then the remaining carousels appear after the last product tile as consecutive full-width stacked carousels
    And they are not merged into one combined carousel

  @BPIS-18-1
  Scenario: Bottom carousels are not duplicated below the grid
    When the feed has rendered interleaved carousels
    Then those carousels do not also appear in a stack below the grid

  @BPIS-22-1
  Scenario: Samples and other top carousels stay above the grid
    Given I am on the brand landing with no search query
    Then above-the-fold sample carousels remain above the product grid
    And they are not moved into later feed pages

  @BPIS-27-1
  Scenario: Interleaved carousels sit on a secondary surface band
    When recommendation carousels appear in the feed
    Then each interleaved carousel has a full-width CORE_BACKGROUND_SECONDARY background
    And that background contrasts with the product grid's default surface

  @BPIS-28-1
  Scenario: Zero product results still show carousels stacked under no-results text
    Given I have applied a search or filter that returns zero products
    And bottom recommendation carousels are eligible
    When the product grid finishes loading
    Then I see no-results text
    And the remaining recommendation carousels appear as consecutive full-width stacked carousels immediately under that text
    And there is no empty product-grid container between the text and the carousels

  @BPIS-29-1
  Scenario: One catalog search serves the tiles, the carousel decision, and the pagination
    Given the brand catalog has products and bottom recommendation carousels are eligible
    When a page of the product feed is composed
    Then the brand catalog product search runs exactly once for that request
    And the product tiles come from that search result
    And the catalog total used to place carousels comes from that same search result
    And the pagination returned with the page comes from that same search result

  @BPIS-29-2
  Scenario: Learning the catalog total does not cost a second search
    Given carousel placement needs the catalog total
    When a page of the product feed is composed
    Then no additional brand catalog product search is issued to obtain that total

  @BPIS-30-1
  Scenario: Carousel rendering is decided from the catalog total, not from page arithmetic
    Given the brand catalog has 18 products
    And page size is 60
    When page 1 of the product feed is composed
    Then remaining tiles before the first insertion point are evaluated as the catalog total minus the insertion position
    And the remaining carousels collapse onto page 1
    And the decision is not taken from page number and page size alone

  @BPIS-31-1
  Scenario: Placement is not decided before the catalog total is known
    When a page of the product feed is composed
    Then carousel placement is decided only after the catalog total for that request is known
    And the carousel placement and the returned pagination reflect the same catalog total

  @BPIS-32-1
  Scenario: Carousels that will not appear are not retrieved
    Given the brand catalog has 5,000 products
    When page 1 of the product feed is composed
    Then no bottom recommendation carousel appears on page 1
    And none of the bottom recommendation carousels retrieve their recommendations for that request

  @BPIS-32-2
  Scenario: Carousels that will appear are still retrieved
    Given the brand catalog has 18 products
    When page 1 of the product feed is composed
    Then the remaining carousels collapse onto page 1
    And each carousel that appears has retrieved its recommendations

  @BPIS-32-3
  Scenario: Zero results still retrieves the carousels that are shown
    Given I have applied a search or filter that returns zero products
    And bottom recommendation carousels are eligible
    When the product grid finishes loading
    Then each carousel shown under the no-results text has retrieved its recommendations
