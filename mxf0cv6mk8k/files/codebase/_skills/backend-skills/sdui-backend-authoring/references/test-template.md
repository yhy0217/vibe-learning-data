# SDUI Factory Test Template

Use this reference when generating a test class for an SDUI factory.

---

## General conventions

- Pure `object` factories need **no mocking** -- call the factory directly
- Use `internal class` with `@TagProductArea` matching the factory
- Declare `private lateinit var components` (or `component` for single-component factories) populated in `@BeforeEach`
- Declare private vals for all shared test data:
  - Data list (e.g., `private val testMissions = listOf(...)`)
  - Header title (e.g., `private val testHeaderTitle = "..."`)
  - Request ID (e.g., `private val testRequestId = "test-request-id"`)
- Minimize repetition by extracting shared setup to `@BeforeEach`

---

## Test structure

### Multi-component factory

```kotlin
@TagProductArea(ProductArea.YOUR_PRODUCT_AREA)
internal class YourFactoryTest {

    private val testRequestId = "test-request-id"
    private val testHeaderTitle = "Section title"
    private val testData = listOf(
        YourDataModel(token = "token_1", name = "Item One", imageUrl = "https://example.com/1.jpg"),
        YourDataModel(token = "token_2", name = "Item Two", imageUrl = "https://example.com/2.jpg"),
    )

    private lateinit var components: List<Component>

    @BeforeEach
    fun setUp() {
        components = YourFactory.buildComponents(testData, testHeaderTitle, testRequestId)
    }

    @Test
    fun `empty input returns empty list`() {
        val result = YourFactory.buildComponents(emptyList(), testHeaderTitle, testRequestId)
        assertThat(result).isEmpty()
    }

    @Test
    fun `header component is correctly constructed`() {
        val header = components.first()
        assertThat(header.headerComponent).isNotNull()
        val titleContent = header.headerComponent!!.titleElement
            ?.slateTextSegments?.first()?.content
        assertThat(titleContent).isEqualTo(testHeaderTitle)
        assertThat(header.loggingData?.requestId).isEqualTo(testRequestId)
        // Add spacing assertions as appropriate
    }

    @Test
    fun `cards are correctly constructed`() {
        assertThat(components).hasSize(testData.size + 1)
        testData.forEachIndexed { index, data ->
            val card = components[index + 1]
            // Assert component type
            assertThat(card.yourComponentField).isNotNull()
            // Assert text
            assertThat(card.yourComponentField!!.mainText?.slateTextSegments?.first()?.content)
                .isEqualTo(data.name)
            // Assert image (use imageElement?.url, NOT the deprecated url field)
            assertThat(card.yourComponentField!!.mainImage?.imageElement?.url)
                .isEqualTo(data.imageUrl)
            // Assert logging
            assertThat(card.loggingData?.requestId).isEqualTo(testRequestId)
            assertThat(card.loggingData?.componentInstanceIdentifier).isEqualTo(data.token)
        }
    }
}
```

### Multi-component `@Singleton` factory (with injected dependencies)

Use when the factory is a `@Singleton internal class` (e.g., it injects `UrlFactory.Builder.Provider`
or `StringTranslator`). Construct the factory in `@BeforeEach` using mocks or real implementations.

> **UrlFactory.Builder.Provider**: always use mockk — this interface has no `Fake*` or `Test*`
> double in the codebase and its Builder chain cannot be constructed without DI. Skip the find
> command below for this dependency only.

If the injected dependency has a lightweight real implementation suitable for unit tests (e.g. a
no-op or in-memory stub), prefer it over mockk to make assertions on actual output rather than mock
return values. Use mockk when the dependency has side effects or requires network/IO. For all other
injected dependencies, run `find $REPO_ROOT \( -name "Fake*.kt" -o -name "Test*.kt" \) | grep -i <DependencyName>`
before reaching for mockk (`REPO_ROOT` is provided by the factory skill Step 4; if running this
template standalone, obtain it with `git rev-parse --show-toplevel`).

```kotlin
@TagProductArea(ProductArea.YOUR_PRODUCT_AREA)
internal class YourInjectableFactoryTest {

    private val testRequestId = "test-request-id"
    private val testHeaderTitle = "Section title"
    private val testData = listOf(
        YourDataModel(token = "token_1", name = "Item One", imageUrl = "https://example.com/1.jpg"),
        YourDataModel(token = "token_2", name = "Item Two", imageUrl = "https://example.com/2.jpg"),
    )

    private val mockUrlFactory = mockk<UrlFactory>()
    private val mockUrlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private lateinit var factory: YourInjectableFactory
    private lateinit var components: List<Component>

    @BeforeEach
    fun setUp() {
        every { mockUrlFactoryBuilderProvider.get().build(viewOnTheWeb = true) } returns mockUrlFactory
        every { mockUrlFactory.yourPage(token = any(), refType = any()) } returns mockk {
            every { getRelative() } returns "/your/page/token_1"
        }
        factory = YourInjectableFactory(urlFactoryBuilderProvider = mockUrlFactoryBuilderProvider)
        components = factory.buildComponents(testData, testHeaderTitle, testRequestId)
    }

    @Test
    fun `empty input returns empty list`() {
        val result = factory.buildComponents(emptyList(), testHeaderTitle, testRequestId)
        assertThat(result).isEmpty()
    }

    @Test
    fun `header component is correctly constructed`() {
        val header = components.first()
        assertThat(header.headerComponent).isNotNull()
        val titleContent = header.headerComponent!!.titleElement
            ?.slateTextSegments?.first()?.content
        assertThat(titleContent).isEqualTo(testHeaderTitle)
        assertThat(header.loggingData?.requestId).isEqualTo(testRequestId)
    }

    @Test
    fun `cards are correctly constructed`() {
        assertThat(components).hasSize(testData.size + 1)
        testData.forEachIndexed { index, data ->
            val card = components[index + 1]
            assertThat(card.yourComponentField).isNotNull()
            assertThat(card.yourComponentField!!.mainText?.slateTextSegments?.first()?.content)
                .isEqualTo(data.name)
            assertThat(card.loggingData?.requestId).isEqualTo(testRequestId)
            assertThat(card.loggingData?.componentInstanceIdentifier).isEqualTo(data.token)
        }
    }

    @Test
    fun `onClick navigates to correct URL`() {
        val card = components[1]
        assertThat(card.onClick.first().navigate?.link).isEqualTo("/your/page/token_1")
    }
}
```

### Single-component factory

```kotlin
@TagProductArea(ProductArea.YOUR_PRODUCT_AREA)
internal class YourComponentFactoryTest {

    private val testRequestId = "test-request-id"
    private lateinit var component: Component

    @BeforeEach
    fun setUp() {
        component = YourFactory.buildComponent(/* inputs */, testRequestId)
    }

    @Test
    fun `component is correctly constructed`() {
        assertThat(component.yourComponentField).isNotNull()
        // Assert individual fields
    }
}
```

---

## Key assertion patterns

> **Before writing any assertion path below, verify the path against the factory source read in
> Step 4.** Do not copy paths from these examples directly — they are illustrative only and will
> differ for your component. Read the factory source to determine which fields it actually sets and
> what type wraps each value; if the factory changes, the assertion paths change too.

### Text content

```kotlin
assertThat(component.fieldName?.slateTextSegments?.first()?.content).isEqualTo("expected")
```

### Text color

```kotlin
assertThat(component.fieldName?.slateTextSegments?.first()?.color)
    .isEqualTo(ColorTokenKey.CORE_TEXT_SECONDARY)
```

### Image URL (use `imageElement?.url`, NOT the deprecated `url` property)

```kotlin
assertThat(component.mainImage?.imageElement?.url).isEqualTo("https://example.com/image.jpg")
```

### Image corner radius

```kotlin
assertThat(component.mainImage?.cornerRadius).isEqualTo(Radius.RADIUS_S)
```

### Icon type

```kotlin
assertThat(component.actionIcon?.icon?.type).isEqualTo(FaireIcon.Type.CHEVRON)
```

### Simple spacing

```kotlin
assertThat(card.style?.topSpacing).isEqualTo(Spacing.XS)
assertThat(card.style?.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
```

### Responsive spacing

```kotlin
assertThat(header.style?.responsiveTopSpacing).isEqualTo(
    ResponsiveSpacing(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.SPACING_NONE),
)
```

### Logging data

```kotlin
assertThat(component.loggingData?.requestId).isEqualTo(testRequestId)
assertThat(component.loggingData?.componentInstanceIdentifier).isEqualTo(data.token)
```

---

## Example: MissionCardComponentFactoryTest (reference implementation)

```kotlin
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class MissionCardComponentFactoryTest {

    private val testHeaderTitle = "Your recent searches, expanded"
    private val testRequestId = "test-request-id"

    private val testMissions = listOf(
        MissionData(
            missionToken = "token_1",
            missionName = "Rooibos: loose leaf, blended, organic",
            imageUrl = "https://example.com/image1.jpg",
            numberOfViews = 3,
        ),
        MissionData(
            missionToken = "token_2",
            missionName = "Ceramic heart dishes: 6 to 8 inches",
            imageUrl = "https://example.com/image2.jpg",
            numberOfViews = 5,
        ),
    )

    private lateinit var components: List<Component>

    @BeforeEach
    fun setUp() {
        components = MissionCardComponentFactory.buildComponents(testMissions, testHeaderTitle, testRequestId)
    }

    @Test
    fun `empty missions list returns empty list`() {
        val result = MissionCardComponentFactory.buildComponents(emptyList(), testHeaderTitle, testRequestId)
        assertThat(result).isEmpty()
    }

    @Test
    fun `header component is correctly constructed`() {
        val header = components.first()
        assertThat(header.headerComponent).isNotNull()
        val titleContent = header.headerComponent!!.titleElement
            ?.slateTextSegments?.first()?.content
        assertThat(titleContent).isEqualTo(testHeaderTitle)
        assertThat(header.style?.responsiveTopSpacing).isEqualTo(
            ResponsiveSpacing(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.SPACING_NONE),
        )
        assertThat(header.loggingData?.requestId).isEqualTo(testRequestId)
    }

    @Test
    fun `refinement cards are correctly constructed`() {
        assertThat(components).hasSize(3)
        testMissions.forEachIndexed { index, mission ->
            val card = components[index + 1]
            val banner = card.simpleActionBannerComponent
            assertThat(banner).isNotNull()
            assertThat(banner!!.mainText?.slateTextSegments?.first()?.content).isEqualTo(mission.missionName)
            val descriptionSegment = banner.description?.slateTextSegments?.first()
            assertThat(descriptionSegment?.content).isEqualTo("${mission.numberOfViews} viewed")
            assertThat(descriptionSegment?.color).isEqualTo(ColorTokenKey.CORE_TEXT_SECONDARY)
            assertThat(banner.mainImage?.imageElement?.url).isEqualTo(mission.imageUrl)
            assertThat(banner.mainImage?.cornerRadius).isEqualTo(Radius.RADIUS_S)
            assertThat(banner.actionIcon?.icon?.type).isEqualTo(FaireIcon.Type.CHEVRON)
            assertThat(card.style?.topSpacing).isEqualTo(Spacing.XS)
            assertThat(card.style?.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(card.loggingData?.requestId).isEqualTo(testRequestId)
            assertThat(card.loggingData?.componentInstanceIdentifier).isEqualTo(mission.missionToken)
        }
    }
}
```
