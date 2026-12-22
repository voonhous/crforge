/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

plugins {
    `java-library`
}

dependencies {
    api(project(":core"))

    // The configured game tables of the core's test fixtures
    testImplementation(testFixtures(project(":core")))

    // The example battles' scenarios and listings are JSON
    testImplementation(libs.jackson.databind)
}

tasks.test {
    // The example battles (examples/<version>/), which a whole-battle check plays.
    val examples = rootProject.file("examples")
    inputs.dir(examples).withPropertyName("examples")
    systemProperty("crforge.examples", examples.absolutePath)
}
