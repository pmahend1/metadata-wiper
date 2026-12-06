import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.jetbrains.kotlin.jvm) apply false
    alias(libs.plugins.kotlinx.kover) apply false
}

// Gradle prints nothing for passing tests, so report each test task's totals and any failure in full.
subprojects {
    tasks.withType<Test>().configureEach {
        testLogging {
            events(TestLogEvent.FAILED)
            exceptionFormat = TestExceptionFormat.FULL
        }
        val taskPath = path
        addTestListener(object : TestListener {
            override fun beforeSuite(suite: TestDescriptor) {
            }

            override fun beforeTest(testDescriptor: TestDescriptor) {
            }

            override fun afterTest(testDescriptor: TestDescriptor,
                                   result: TestResult) {
            }

            override fun afterSuite(suite: TestDescriptor,
                                    result: TestResult) {
                if (suite.parent == null) {
                    println("$taskPath: ${result.testCount} tests, ${result.successfulTestCount} passed, ${result.failedTestCount} failed, ${result.skippedTestCount} skipped")
                }
            }
        })
    }
}
