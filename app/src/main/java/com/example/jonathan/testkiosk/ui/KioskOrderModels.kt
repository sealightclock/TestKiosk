package com.example.jonathan.testkiosk.ui

import java.util.Locale

/**
 * Menu categories displayed in the fast-food self-ordering kiosk interface.
 */
enum class MenuCategory(val displayName: String) {
    TACOS("Tacos"),
    BURRITOS("Burritos"),
    SIDES("Sides"),
    DRINKS("Drinks")
}

/**
 * Immutable menu item available for selection on the kiosk ordering screen.
 */
data class MenuItem(
    val id: String,
    val name: String,
    val description: String,
    val priceCents: Int,
    val calories: Int,
    val category: MenuCategory
)

/**
 * Represents a menu item and its selected quantity inside the customer's cart.
 */
data class CartLine(
    val item: MenuItem,
    val quantity: Int
) {
    val lineTotalCents: Int get() = item.priceCents * quantity
}

/**
 * Immutable shopping cart model supporting item addition, decrement, clearing, and tax totals.
 */
data class KioskCart(
    val lines: Map<String, CartLine> = emptyMap()
) {
    val totalItemCount: Int
        get() = lines.values.sumOf { it.quantity }

    val subtotalCents: Int
        get() = lines.values.sumOf { it.lineTotalCents }

    /** Computes estimated sales tax (8.25%) rounded to the nearest cent. */
    val taxCents: Int
        get() = ((subtotalCents * TAX_RATE_BASIS_POINTS) + 5_000) / 10_000

    val totalCents: Int
        get() = subtotalCents + taxCents

    val isEmpty: Boolean
        get() = lines.isEmpty()

    /** Returns a new [KioskCart] with [item] incremented by one. */
    fun addItem(item: MenuItem): KioskCart {
        val current = lines[item.id]
        val updatedLine = if (current == null) {
            CartLine(item = item, quantity = 1)
        } else {
            current.copy(quantity = current.quantity + 1)
        }
        return copy(lines = lines + (item.id to updatedLine))
    }

    /** Returns a new [KioskCart] with [itemId] decremented by one, removing it at zero. */
    fun removeItem(itemId: String): KioskCart {
        val current = lines[itemId] ?: return this
        return if (current.quantity <= 1) {
            copy(lines = lines - itemId)
        } else {
            copy(lines = lines + (itemId to current.copy(quantity = current.quantity - 1)))
        }
    }

    /** Returns the selected quantity for [itemId], or zero if not in cart. */
    fun quantityOf(itemId: String): Int = lines[itemId]?.quantity ?: 0

    companion object {
        private const val TAX_RATE_BASIS_POINTS = 825 // 8.25%
    }
}

/**
 * Formats an integer price in cents as a US dollar string (e.g. `499` -> `"$4.99"`).
 */
fun formatPriceCents(cents: Int): String {
    val dollars = cents / 100
    val remainder = cents % 100
    return String.format(Locale.US, "$%d.%02d", dollars, remainder)
}

/**
 * Sample fast-food kiosk menu catalog used to demonstrate a Taco Bell-style self-ordering screen.
 */
object KioskMenuCatalog {
    val items: List<MenuItem> = listOf(
        MenuItem(
            id = "taco_crunchy",
            name = "Crunchy Beef Taco",
            description = "Seasoned beef, crisp lettuce, and real cheddar in a crunchy corn shell.",
            priceCents = 249,
            calories = 170,
            category = MenuCategory.TACOS
        ),
        MenuItem(
            id = "taco_supreme",
            name = "Soft Taco Supreme",
            description = "Warm flour tortilla with seasoned beef, sour cream, lettuce, and tomatoes.",
            priceCents = 319,
            calories = 210,
            category = MenuCategory.TACOS
        ),
        MenuItem(
            id = "taco_dorito",
            name = "Nacho Crunch Taco",
            description = "Zesty nacho-cheese shell packed with seasoned beef and fresh toppings.",
            priceCents = 349,
            calories = 190,
            category = MenuCategory.TACOS
        ),
        MenuItem(
            id = "taco_chicken",
            name = "Grilled Chicken Taco",
            description = "Cantina-style marinated chicken with avocado ranch and pico de gallo.",
            priceCents = 369,
            calories = 200,
            category = MenuCategory.TACOS
        ),
        MenuItem(
            id = "burrito_5layer",
            name = "Beefy 5-Layer Burrito",
            description = "Seasoned beef, refried beans, warm nacho cheese, sour cream, and cheddar.",
            priceCents = 449,
            calories = 490,
            category = MenuCategory.BURRITOS
        ),
        MenuItem(
            id = "burrito_bean",
            name = "Classic Bean Burrito",
            description = "Creamy refried beans, zesty red sauce, diced onions, and cheddar cheese.",
            priceCents = 279,
            calories = 350,
            category = MenuCategory.BURRITOS
        ),
        MenuItem(
            id = "burrito_grilled",
            name = "Grilled Cheese Burrito",
            description = "Double cheese grilled on the outside with seasoned rice, beef, and fiesta strips.",
            priceCents = 549,
            calories = 710,
            category = MenuCategory.BURRITOS
        ),
        MenuItem(
            id = "side_nachos",
            name = "Chips & Nacho Cheese",
            description = "Crisp tortilla chips paired with warm, creamy nacho cheese dip.",
            priceCents = 269,
            calories = 220,
            category = MenuCategory.SIDES
        ),
        MenuItem(
            id = "side_fries",
            name = "Seasoned Nacho Fries",
            description = "Boldly spiced golden fries served hot with nacho cheese dipping sauce.",
            priceCents = 299,
            calories = 330,
            category = MenuCategory.SIDES
        ),
        MenuItem(
            id = "side_twists",
            name = "Cinnamon Twists",
            description = "Light, crispy puffed corn twists dusted with sweet cinnamon sugar.",
            priceCents = 179,
            calories = 170,
            category = MenuCategory.SIDES
        ),
        MenuItem(
            id = "drink_freeze",
            name = "Tropical Lime Freeze",
            description = "Ice-cold citrus freeze blended smooth for maximum refreshment.",
            priceCents = 329,
            calories = 190,
            category = MenuCategory.DRINKS
        ),
        MenuItem(
            id = "drink_soda",
            name = "Large Fountain Drink",
            description = "Choice of cold fountain beverages over crushed ice.",
            priceCents = 259,
            calories = 240,
            category = MenuCategory.DRINKS
        )
    )

    fun itemsFor(category: MenuCategory): List<MenuItem> {
        return items.filter { it.category == category }
    }
}
