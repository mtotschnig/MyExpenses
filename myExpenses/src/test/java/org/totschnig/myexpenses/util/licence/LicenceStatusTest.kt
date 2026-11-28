package org.totschnig.myexpenses.util.licence

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.totschnig.myexpenses.model.ContribFeature

class LicenceStatusTest {

    // --- isAtLeast ---

    @Test
    fun isAtLeast_nullSatisfiesNull() {
        val status: LicenceStatus? = null
        assertTrue(status isAtLeast null)
    }

    @Test
    fun isAtLeast_anyNonNullSatisfiesNull() {
        LicenceStatus.entries.forEach { status ->
            assertTrue("$status should satisfy null", status isAtLeast null)
        }
    }

    @Test
    fun isAtLeast_nullDoesNotSatisfyNonNull() {
        val status: LicenceStatus? = null
        LicenceStatus.entries.forEach { required ->
            assertFalse("null should not satisfy $required", status isAtLeast required)
        }
    }

    @Test
    fun isAtLeast_statusSatisfiesItself() {
        LicenceStatus.entries.forEach { status ->
            assertTrue("$status should satisfy itself", status isAtLeast status)
        }
    }

    @Test
    fun isAtLeast_higherSatisfiesLower() {
        assertTrue(LicenceStatus.EXTENDED isAtLeast LicenceStatus.CONTRIB)
        assertTrue(LicenceStatus.PROFESSIONAL isAtLeast LicenceStatus.EXTENDED)
        assertTrue(LicenceStatus.PROFESSIONAL isAtLeast LicenceStatus.CONTRIB)
    }

    @Test
    fun isAtLeast_lowerDoesNotSatisfyHigher() {
        assertFalse(LicenceStatus.CONTRIB isAtLeast LicenceStatus.EXTENDED)
        assertFalse(LicenceStatus.CONTRIB isAtLeast LicenceStatus.PROFESSIONAL)
        assertFalse(LicenceStatus.EXTENDED isAtLeast LicenceStatus.PROFESSIONAL)
    }

    // --- isLowerThan ---

    @Test
    fun isLowerThan_nullIsLowerThanAnyNonNull() {
        val status: LicenceStatus? = null
        LicenceStatus.entries.forEach { other ->
            assertTrue("null should be lower than $other", status isLowerThan other)
        }
    }

    @Test
    fun isLowerThan_statusIsNotLowerThanItself() {
        LicenceStatus.entries.forEach { status ->
            assertFalse("$status should not be lower than itself", status isLowerThan status)
        }
    }

    @Test
    fun isLowerThan_lowerIsLowerThanHigher() {
        assertTrue(LicenceStatus.CONTRIB isLowerThan LicenceStatus.EXTENDED)
        assertTrue(LicenceStatus.CONTRIB isLowerThan LicenceStatus.PROFESSIONAL)
        assertTrue(LicenceStatus.EXTENDED isLowerThan LicenceStatus.PROFESSIONAL)
    }

    @Test
    fun isLowerThan_higherIsNotLowerThanLower() {
        assertFalse(LicenceStatus.EXTENDED isLowerThan LicenceStatus.CONTRIB)
        assertFalse(LicenceStatus.PROFESSIONAL isLowerThan LicenceStatus.EXTENDED)
    }

    // --- contains ---

    private val contribFeature: ContribFeature =
        ContribFeature.entries.first { it.licenceStatus == LicenceStatus.CONTRIB }

    private val extendedFeature: ContribFeature =
        ContribFeature.entries.first { it.licenceStatus == LicenceStatus.EXTENDED }

    @Test
    fun contains_nullFeatureCoveredByNullStatus() {
        val status: LicenceStatus? = null
        val feature: ContribFeature? = null
        assertTrue(feature in status)
    }

    @Test
    fun contains_nullFeatureCoveredByAnyNonNullStatus() {
        val feature: ContribFeature? = null
        LicenceStatus.entries.forEach { status ->
            assertTrue("null feature should be covered by $status", feature in status)
        }
    }

    @Test
    fun contains_nonNullFeatureNotCoveredByNullStatus() {
        val status: LicenceStatus? = null
        assertFalse(contribFeature in status)
    }

    @Test
    fun contains_statusCoversMatchingOrLowerTierFeature() {
        assertTrue(contribFeature in LicenceStatus.CONTRIB)
        assertTrue(contribFeature in LicenceStatus.EXTENDED)
        assertTrue(extendedFeature in LicenceStatus.PROFESSIONAL)
    }

    @Test
    fun contains_statusDoesNotCoverHigherTierFeature() {
        assertFalse(extendedFeature in LicenceStatus.CONTRIB)
    }
}
