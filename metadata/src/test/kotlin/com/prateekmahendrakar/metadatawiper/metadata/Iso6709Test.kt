package com.prateekmahendrakar.metadatawiper.metadata

import org.junit.Assert.assertEquals
import org.junit.Test

class Iso6709Test {

    // region Methods

    @Test
    fun readsDegreesWithOrWithoutAnAltitude() {
        assertEquals("48.858200, 2.294500", Iso6709.coordinates("+48.8582+002.2945/"))
        assertEquals("-33.856800, 151.215300", Iso6709.coordinates("-33.8568+151.2153+005.000/"))
    }

    @Test
    fun leavesOtherTextAndZeroedPositionsEmpty() {
        assertEquals("", Iso6709.coordinates("Paris"))
        assertEquals("", Iso6709.coordinates("+00.0000+000.0000/"))
        assertEquals("", Iso6709.format(0.0, 0.0))
    }

    // endregion Methods
}
