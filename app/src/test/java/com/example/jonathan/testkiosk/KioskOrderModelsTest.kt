package com.example.jonathan.testkiosk

import com.example.jonathan.testkiosk.ui.KioskCart
import com.example.jonathan.testkiosk.ui.KioskMenuCatalog
import com.example.jonathan.testkiosk.ui.MenuCategory
import com.example.jonathan.testkiosk.ui.formatPriceCents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [KioskCart], [KioskMenuCatalog], and currency formatting utilities.
 */
class KioskOrderModelsTest {

    @Test
    fun cartTracksItemQuantitiesAndTotalsCorrectly() {
        val taco = KioskMenuCatalog.itemsFor(MenuCategory.TACOS).first()
        val drink = KioskMenuCatalog.itemsFor(MenuCategory.DRINKS).first()

        var cart = KioskCart()
        assertTrue(cart.isEmpty)

        cart = cart.addItem(taco).addItem(taco).addItem(drink)
        assertEquals(3, cart.totalItemCount)
        assertEquals(2, cart.quantityOf(taco.id))
        assertEquals(1, cart.quantityOf(drink.id))

        val expectedSubtotal = taco.priceCents * 2 + drink.priceCents
        assertEquals(expectedSubtotal, cart.subtotalCents)
        assertEquals(cart.subtotalCents + cart.taxCents, cart.totalCents)

        cart = cart.removeItem(taco.id).removeItem(taco.id)
        assertEquals(0, cart.quantityOf(taco.id))
        assertEquals(1, cart.totalItemCount)
    }

    @Test
    fun formatPriceCentsFormatsDollarsAndCents() {
        assertEquals("$0.00", formatPriceCents(0))
        assertEquals("$0.05", formatPriceCents(5))
        assertEquals("$2.49", formatPriceCents(249))
        assertEquals("$12.00", formatPriceCents(1200))
    }

    @Test
    fun catalogContainsItemsForEveryCategory() {
        MenuCategory.entries.forEach { category ->
            assertTrue(
                "Expected menu items for category $category",
                KioskMenuCatalog.itemsFor(category).isNotEmpty()
            )
        }
    }
}
