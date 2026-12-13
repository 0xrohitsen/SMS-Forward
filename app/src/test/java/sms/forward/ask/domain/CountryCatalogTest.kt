package sms.forward.ask.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class CountryCatalogTest {

    @Test
    fun `resolve distinguishes US and Canada sharing calling code 1`() {
        val us = CountryCatalog.resolve("US", "1")
        val ca = CountryCatalog.resolve("CA", "1")

        assertEquals("US", us.iso)
        assertEquals("CA", ca.iso)
        assertEquals(CountryCatalog.countries.indexOfFirst { it.iso == "US" }, CountryCatalog.indexOf("US", "1"))
        assertEquals(CountryCatalog.countries.indexOfFirst { it.iso == "CA" }, CountryCatalog.indexOf("CA", "1"))
    }

    @Test
    fun `resolve falls back to calling code when iso is blank`() {
        val fallbackIn = CountryCatalog.resolve("", "91")
        val fallbackOne = CountryCatalog.resolve("", "1")

        assertEquals("IN", fallbackIn.iso)
        assertEquals("CA", fallbackOne.iso)
    }
}
