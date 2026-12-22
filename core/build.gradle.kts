/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

plugins {
    `java-library`
    // Test helpers other modules' tests share, such as the game tables of a named data version
    `java-test-fixtures`
}

dependencies {
    // The battle core reads the game's own tables, which are JSON
    implementation(libs.jackson.databind)

    // Scenarios writes replay scenarios, which are JSON
    testFixturesImplementation(libs.jackson.databind)

    // Lombok
    compileOnly(libs.lombok)
    annotationProcessor(libs.lombok)
    testCompileOnly(libs.lombok)
    testAnnotationProcessor(libs.lombok)
}

// With test fixtures, the tests run against core's jar in place of its classes folder. The
// fidelity ledger scans the classes folder its own class was loaded from, so put it first.
tasks.test {
    classpath = sourceSets.main.get().output + classpath
    // Many test classes keep a copy of the tables, altered for the test, for the whole run; past
    // the default 512 MB the arenas table tipped the run over.
    maxHeapSize = "1g"
    // The example battles (examples/<version>/), which a whole-battle check plays.
    val examples = rootProject.file("examples")
    inputs.dir(examples).withPropertyName("examples")
    systemProperty("crforge.examples", examples.absolutePath)
}

// Prints how much of the simulation is established behaviour and how much is still inferred.
tasks.register<JavaExec>("fidelityReport") {
    group = "verification"
    description = "Prints the simulation fidelity ledger."
    mainClass.set("org.crforge.core.fidelity.FidelityLedger")
    classpath = sourceSets["main"].runtimeClasspath
}
