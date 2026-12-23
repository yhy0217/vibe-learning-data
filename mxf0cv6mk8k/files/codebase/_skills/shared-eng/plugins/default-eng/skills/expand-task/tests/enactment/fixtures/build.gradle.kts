plugins {
    id("faire.kotlin")
}

productAreas {
    area("shipping")
}

dependencies {
    implementation("javax.ws.rs:javax.ws.rs-api:2.1.1")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
}
