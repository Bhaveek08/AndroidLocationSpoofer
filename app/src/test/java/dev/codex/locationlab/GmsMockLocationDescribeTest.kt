package dev.codex.locationlab

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The description strings are the only explanation a user gets for why Google Maps is not following,
 * and they are rendered in two places, so they are worth pinning down.
 */
class GmsMockLocationDescribeTest {
    @Test
    fun engagedSaysGoogleAppsAreBeingServed() {
        val text = GmsMockLocation.describe(GmsMockLocation.STATE_ENGAGED, null)
        assertTrue(text.contains("engaged"))
        assertTrue("A user needs to know this is the Google Maps path.", text.contains("Google Maps"))
    }

    @Test
    fun aRefusalCarriesThePlayServicesReason() {
        val text = GmsMockLocation.describe(GmsMockLocation.STATE_REFUSED, "not the selected mock app")
        assertTrue(text.startsWith("refused"))
        assertTrue(text.contains("not the selected mock app"))
    }

    @Test
    fun aRefusalWithoutAReasonDoesNotRenderAnEmptyDash() {
        val text = GmsMockLocation.describe(GmsMockLocation.STATE_REFUSED, null)
        assertEqualsIgnoringCase("refused", text)
    }

    @Test
    fun aDeviceWithoutPlayServicesIsToldWhatStillWorks() {
        val text = GmsMockLocation.describe(GmsMockLocation.STATE_UNAVAILABLE, null)
        assertTrue(text.contains("no Google Play Services"))
        assertTrue("It should not read as a failure the user can fix.", text.contains("platform providers"))
    }

    @Test
    fun anUnknownStateFallsBackInsteadOfThrowing() {
        val text = GmsMockLocation.describe("something-new", null)
        assertFalse(text.isBlank())
    }

    private fun assertEqualsIgnoringCase(expected: String, actual: String) {
        assertTrue("Expected \"$expected\" but was \"$actual\"", expected.equals(actual, ignoreCase = true))
    }
}
