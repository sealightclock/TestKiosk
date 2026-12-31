package com.example.jonathan.testkiosk.ui

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.jonathan.testkiosk.kiosk.KioskPinAuthenticator
import com.example.jonathan.testkiosk.kiosk.KioskStatus
import com.example.jonathan.testkiosk.kiosk.PinVerificationResult
import com.example.jonathan.testkiosk.kiosk.SecretGestureDetector
import com.example.jonathan.testkiosk.ui.theme.TestKioskTheme
import kotlinx.coroutines.delay

/**
 * High-level screens in the customer-facing self-ordering kiosk flow.
 */
private enum class KioskCustomerScreen {
    ATTRACT,
    ORDERING,
    CONFIRMATION
}

/**
 * Root composable for the self-ordering kiosk application.
 *
 * Hosts:
 * - The customer-facing Attract, Menu/Cart Ordering, and Order Confirmation screens.
 * - An automatic inactivity watchdog that warns and resets abandoned customer sessions.
 * - An invisible top-left corner hotspot (5 rapid taps) that opens the Admin PIN Keypad
 *   and Internal Admin Control Panel for authorized staff.
 * - A persistent Maintenance Mode banner whenever an administrator temporarily exits lockdown.
 */
@Composable
fun KioskAppRoot(
    kioskStatus: KioskStatus,
    adbProvisioningCommand: String,
    interactionTick: Int,
    onVerifyPin: (String) -> PinVerificationResult,
    onUpdatePin: (String) -> Boolean,
    onExitKioskMode: () -> Unit,
    onReenterKioskMode: () -> Unit,
    onOpenHomeLauncher: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onRebootDevice: () -> Boolean,
    onAdminOverlayVisibilityChanged: (Boolean) -> Unit
) {
    var currentScreen by remember { mutableStateOf(KioskCustomerScreen.ATTRACT) }
    var selectedCategory by remember { mutableStateOf(MenuCategory.TACOS) }
    var cart by remember { mutableStateOf(KioskCart()) }
    var lastOrderNumber by remember { mutableIntStateOf(100) }

    // Idle warning state: appears when a customer stops interacting during an active order.
    var showIdleWarning by remember { mutableStateOf(false) }
    var idleCountdownSeconds by remember { mutableIntStateOf(IDLE_WARNING_COUNTDOWN_SECONDS) }

    // Internal admin authentication and panel visibility state.
    val secretGestureDetector = remember { SecretGestureDetector() }
    var showPinDialog by remember { mutableStateOf(false) }
    var showAdminPanel by remember { mutableStateOf(false) }

    // Notify MainActivity when admin overlays open/close so key interception can adjust cleanly.
    LaunchedEffect(showPinDialog, showAdminPanel) {
        onAdminOverlayVisibilityChanged(showPinDialog || showAdminPanel)
    }

    // Inactivity timer: automatically clears abandoned orders and returns to the Attract screen.
    LaunchedEffect(interactionTick, currentScreen, showPinDialog, showAdminPanel) {
        showIdleWarning = false
        if (currentScreen == KioskCustomerScreen.ORDERING && !showPinDialog && !showAdminPanel) {
            delay(IDLE_TIMEOUT_BEFORE_WARNING_MS)
            showIdleWarning = true
            for (remaining in IDLE_WARNING_COUNTDOWN_SECONDS downTo 1) {
                idleCountdownSeconds = remaining
                delay(1_000L)
            }
            // Countdown expired: reset customer session completely.
            showIdleWarning = false
            cart = KioskCart()
            selectedCategory = MenuCategory.TACOS
            currentScreen = KioskCustomerScreen.ATTRACT
        }
    }

    // Auto-dismiss the PIN prompt after 30 seconds of inactivity so it never stays stuck open.
    LaunchedEffect(showPinDialog, interactionTick) {
        if (showPinDialog) {
            delay(PIN_DIALOG_AUTO_DISMISS_MS)
            showPinDialog = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Visible only when an authorized administrator explicitly paused kiosk lockdown.
            if (kioskStatus.isMaintenanceMode) {
                MaintenanceModeBanner(
                    onOpenAdminPanel = { showAdminPanel = true },
                    onReenterKioskMode = onReenterKioskMode
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (currentScreen) {
                    KioskCustomerScreen.ATTRACT -> {
                        AttractScreen(
                            onStartOrder = {
                                cart = KioskCart()
                                selectedCategory = MenuCategory.TACOS
                                currentScreen = KioskCustomerScreen.ORDERING
                            }
                        )
                    }

                    KioskCustomerScreen.ORDERING -> {
                        OrderingScreen(
                            selectedCategory = selectedCategory,
                            cart = cart,
                            onSelectCategory = { selectedCategory = it },
                            onAddItem = { cart = cart.addItem(it) },
                            onRemoveItem = { cart = cart.removeItem(it.id) },
                            onCancelOrder = {
                                cart = KioskCart()
                                currentScreen = KioskCustomerScreen.ATTRACT
                            },
                            onPlaceOrder = {
                                lastOrderNumber += 1
                                currentScreen = KioskCustomerScreen.CONFIRMATION
                            }
                        )
                    }

                    KioskCustomerScreen.CONFIRMATION -> {
                        OrderConfirmationScreen(
                            orderNumber = lastOrderNumber,
                            totalCents = cart.totalCents,
                            itemCount = cart.totalItemCount,
                            onFinish = {
                                cart = KioskCart()
                                selectedCategory = MenuCategory.TACOS
                                currentScreen = KioskCustomerScreen.ATTRACT
                            }
                        )
                    }
                }
            }
        }

        // Invisible top-left corner hotspot layered above all customer screens.
        // Requires 5 rapid taps within 3 seconds to open the Admin PIN dialog; uses no ripple
        // indication so customers are completely unaware of its presence.
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(84.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (secretGestureDetector.registerTap(SystemClock.elapsedRealtime())) {
                        showPinDialog = true
                    }
                }
        )
    }

    if (showIdleWarning) {
        AlertDialog(
            onDismissRequest = { showIdleWarning = false },
            title = {
                Text(
                    text = "Are you still there?",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Your order will reset in $idleCountdownSeconds seconds to get ready for the next guest.",
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                Button(onClick = { showIdleWarning = false }) {
                    Text("Continue Ordering")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showIdleWarning = false
                        cart = KioskCart()
                        currentScreen = KioskCustomerScreen.ATTRACT
                    }
                ) {
                    Text("Start Over")
                }
            }
        )
    }

    if (showPinDialog) {
        AdminPinDialog(
            onDismiss = { showPinDialog = false },
            onVerifyPin = onVerifyPin,
            onAuthenticated = {
                showPinDialog = false
                showAdminPanel = true
            }
        )
    }

    if (showAdminPanel) {
        InternalAdminPanelDialog(
            kioskStatus = kioskStatus,
            adbProvisioningCommand = adbProvisioningCommand,
            onDismiss = { showAdminPanel = false },
            onExitKioskMode = onExitKioskMode,
            onReenterKioskMode = {
                onReenterKioskMode()
                showAdminPanel = false
            },
            onOpenHomeLauncher = {
                showAdminPanel = false
                onOpenHomeLauncher()
            },
            onOpenSystemSettings = {
                showAdminPanel = false
                onOpenSystemSettings()
            },
            onRebootDevice = onRebootDevice,
            onUpdatePin = onUpdatePin
        )
    }
}

/**
 * Full-screen attract / screensaver view shown when the kiosk is idle between customers.
 * Uses a subtle slow positional drift to help prevent screen burn-in on unattended displays.
 */
@Composable
private fun AttractScreen(onStartOrder: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "burnInShift")
    val driftX by infiniteTransition.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "driftX"
    )
    val driftY by infiniteTransition.animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 23_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "driftY"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF2B1055),
                        Color(0xFF5D1D88),
                        Color(0xFF9C27B0)
                    )
                )
            )
            .clickable(onClick = onStartOrder)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .offset(x = driftX.dp, y = driftY.dp)
                .widthIn(max = 640.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFFFFD54F),
                contentColor = Color(0xFF2B1055)
            ) {
                Text(
                    text = "SELF-ORDER KIOSK",
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp
                )
            }

            Text(
                text = "CRAVE MORE.\nORDER FAST.",
                color = Color.White,
                fontSize = 48.sp,
                lineHeight = 54.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center
            )

            Text(
                text = "Freshly grilled tacos, loaded burritos, nacho fries & ice-cold freezes.",
                color = Color(0xFFEBD9FF),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.White,
                shadowElevation = 8.dp
            ) {
                Text(
                    text = "TAP ANYWHERE TO START ORDER",
                    modifier = Modifier.padding(horizontal = 36.dp, vertical = 22.dp),
                    color = Color(0xFF3E126B),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

/**
 * Adaptive self-ordering screen that switches between a side-by-side layout on wide/tablet
 * kiosk screens and a stacked layout with a bottom checkout bar on narrower portrait screens.
 */
@Composable
private fun OrderingScreen(
    selectedCategory: MenuCategory,
    cart: KioskCart,
    onSelectCategory: (MenuCategory) -> Unit,
    onAddItem: (MenuItem) -> Unit,
    onRemoveItem: (MenuItem) -> Unit,
    onCancelOrder: () -> Unit,
    onPlaceOrder: () -> Unit
) {
    val categoryItems = remember(selectedCategory) { KioskMenuCatalog.itemsFor(selectedCategory) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Kiosk top header bar
        Surface(
            color = Color(0xFF3E126B),
            contentColor = Color.White,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "TEST KIOSK KITCHEN",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                    Text(
                        text = "Tap items to build your order",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFD9C2F2)
                    )
                }

                OutlinedButton(
                    onClick = onCancelOrder,
                    border = BorderStroke(1.5.dp, Color(0xFFFFD54F)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFD54F))
                ) {
                    Text(
                        text = "Start Over",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Category tab strip with generous touch targets for big-screen kiosks
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(vertical = 12.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(MenuCategory.entries) { category ->
                val selected = category == selectedCategory
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) Color(0xFF5D1D88) else MaterialTheme.colorScheme.surface,
                    contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.clickable { onSelectCategory(category) }
                ) {
                    Text(
                        text = category.displayName,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isWideScreen = maxWidth >= 720.dp

            if (isWideScreen) {
                Row(modifier = Modifier.fillMaxSize()) {
                    MenuGrid(
                        items = categoryItems,
                        cart = cart,
                        onAddItem = onAddItem,
                        onRemoveItem = onRemoveItem,
                        modifier = Modifier.weight(0.68f).fillMaxHeight()
                    )

                    CartSidePanel(
                        cart = cart,
                        onAddItem = onAddItem,
                        onRemoveItem = onRemoveItem,
                        onPlaceOrder = onPlaceOrder,
                        modifier = Modifier.weight(0.32f).fillMaxHeight()
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    MenuGrid(
                        items = categoryItems,
                        cart = cart,
                        onAddItem = onAddItem,
                        onRemoveItem = onRemoveItem,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )

                    CompactCartCheckoutBar(
                        cart = cart,
                        onPlaceOrder = onPlaceOrder
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuGrid(
    items: List<MenuItem>,
    cart: KioskCart,
    onAddItem: (MenuItem) -> Unit,
    onRemoveItem: (MenuItem) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 240.dp),
        modifier = modifier,
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(items, key = { it.id }) { item ->
            val quantity = cart.quantityOf(item.id)
            Card(
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = item.name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatPriceCents(item.priceCents),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF5D1D88)
                        )
                    }

                    Text(
                        text = item.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        minLines = 2,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = "${item.calories} Cal",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (quantity == 0) {
                        Button(
                            onClick = { onAddItem(item) },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5D1D88))
                        ) {
                            Text(
                                text = "+ Add to Order",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { onRemoveItem(item) },
                                modifier = Modifier.height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("−", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "$quantity in bag",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Button(
                                onClick = { onAddItem(item) },
                                modifier = Modifier.height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5D1D88))
                            ) {
                                Text("+", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CartSidePanel(
    cart: KioskCart,
    onAddItem: (MenuItem) -> Unit,
    onRemoveItem: (MenuItem) -> Unit,
    onPlaceOrder: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
        ) {
            Text(
                text = "Your Order (${cart.totalItemCount})",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider()

            if (cart.isEmpty) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Your bag is empty.\nSelect items from the menu.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(cart.lines.values.toList(), key = { it.item.id }) { line ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = line.item.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${line.quantity} × ${formatPriceCents(line.item.priceCents)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TextButton(onClick = { onRemoveItem(line.item) }) {
                                    Text("−", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    text = formatPriceCents(line.lineTotalCents),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                TextButton(onClick = { onAddItem(line.item) }) {
                                    Text("+", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()
            Spacer(modifier = Modifier.height(12.dp))

            SummaryRow("Subtotal", formatPriceCents(cart.subtotalCents))
            SummaryRow("Est. Tax", formatPriceCents(cart.taxCents))
            Spacer(modifier = Modifier.height(4.dp))
            SummaryRow("Total", formatPriceCents(cart.totalCents), bold = true)

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onPlaceOrder,
                enabled = !cart.isEmpty,
                modifier = Modifier.fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B))
            ) {
                Text(
                    text = if (cart.isEmpty) "Add Items to Checkout" else "Place Order • ${formatPriceCents(cart.totalCents)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun CompactCartCheckoutBar(
    cart: KioskCart,
    onPlaceOrder: () -> Unit
) {
    Surface(
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "${cart.totalItemCount} item${if (cart.totalItemCount == 1) "" else "s"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Total: ${formatPriceCents(cart.totalCents)}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF5D1D88)
                )
            }

            Button(
                onClick = onPlaceOrder,
                enabled = !cart.isEmpty,
                modifier = Modifier.height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B))
            ) {
                Text(
                    text = "Place Order",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Normal
        )
        Text(
            text = value,
            style = if (bold) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Medium
        )
    }
}

/**
 * Confirmation view displayed after checkout with an automatic countdown back to the Attract Screen.
 */
@Composable
private fun OrderConfirmationScreen(
    orderNumber: Int,
    totalCents: Int,
    itemCount: Int,
    onFinish: () -> Unit
) {
    var secondsRemaining by remember { mutableIntStateOf(CONFIRMATION_AUTO_RESET_SECONDS) }

    LaunchedEffect(orderNumber) {
        for (sec in CONFIRMATION_AUTO_RESET_SECONDS downTo 1) {
            secondsRemaining = sec
            delay(1_000L)
        }
        onFinish()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1B5E20))
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.widthIn(max = 520.dp),
            shape = RoundedCornerShape(28.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier.padding(36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "ORDER CONFIRMED!",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF1B5E20)
                )
                Text(
                    text = "#$orderNumber",
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$itemCount item${if (itemCount == 1) "" else "s"} • ${formatPriceCents(totalCents)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Please pick up your order at the counter when your number is called.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onFinish,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "Start New Order ($secondsRemaining s)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * High-visibility top banner shown only while an administrator has paused kiosk lockdown.
 */
@Composable
private fun MaintenanceModeBanner(
    onOpenAdminPanel: () -> Unit,
    onReenterKioskMode: () -> Unit
) {
    Surface(color = Color(0xFFD84315), contentColor = Color.White) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "MAINTENANCE MODE — Kiosk Lockdown Paused",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenAdminPanel,
                    border = BorderStroke(1.dp, Color.White),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Text("Admin Panel")
                }
                Button(
                    onClick = onReenterKioskMode,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFFD84315)
                    )
                ) {
                    Text("Re-lock Kiosk", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Self-contained numeric PIN dialog triggered by the secret 5-tap corner gesture.
 * Includes an on-screen keypad so authentication works reliably without a system IME.
 */
@Composable
private fun AdminPinDialog(
    onDismiss: () -> Unit,
    onVerifyPin: (String) -> PinVerificationResult,
    onAuthenticated: () -> Unit
) {
    var enteredPin by remember { mutableStateOf("") }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = true)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 8.dp,
            modifier = Modifier.widthIn(max = 380.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Internal Admin Access",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Enter administrator PIN to manage or exit kiosk mode.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                // Masked PIN dot indicators
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.height(32.dp)
                ) {
                    val dotCount = maxOf(4, enteredPin.length)
                    repeat(dotCount) { index ->
                        val filled = index < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }

                if (feedbackMessage != null) {
                    Text(
                        text = feedbackMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Touch-friendly 3x4 numeric keypad
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("CLR", "0", "⌫")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { rowKeys ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowKeys.forEach { key ->
                                OutlinedButton(
                                    onClick = {
                                        feedbackMessage = null
                                        when (key) {
                                            "CLR" -> enteredPin = ""
                                            "⌫" -> if (enteredPin.isNotEmpty()) {
                                                enteredPin = enteredPin.dropLast(1)
                                            }
                                            else -> if (enteredPin.length < KioskPinAuthenticator.MAX_PIN_LENGTH) {
                                                enteredPin += key
                                            }
                                        }
                                    },
                                    modifier = Modifier.width(88.dp).height(54.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        text = key,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            when (val result = onVerifyPin(enteredPin)) {
                                PinVerificationResult.Success -> onAuthenticated()
                                is PinVerificationResult.Invalid -> {
                                    enteredPin = ""
                                    feedbackMessage =
                                        "Incorrect PIN. ${result.remainingAttempts} attempt(s) remaining."
                                }
                                is PinVerificationResult.LockedOut -> {
                                    enteredPin = ""
                                    feedbackMessage =
                                        "Too many failed attempts. Try again in ${result.remainingSeconds}s."
                                }
                            }
                        },
                        enabled = enteredPin.length >= KioskPinAuthenticator.MIN_PIN_LENGTH,
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Unlock")
                    }
                }
            }
        }
    }
}

/**
 * Internal administrator control panel providing live kiosk diagnostics, kiosk mode exit/re-entry,
 * system launcher/settings navigation, device reboot, and Admin PIN rotation.
 */
@Composable
private fun InternalAdminPanelDialog(
    kioskStatus: KioskStatus,
    adbProvisioningCommand: String,
    onDismiss: () -> Unit,
    onExitKioskMode: () -> Unit,
    onReenterKioskMode: () -> Unit,
    onOpenHomeLauncher: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onRebootDevice: () -> Boolean,
    onUpdatePin: (String) -> Boolean
) {
    var newPinInput by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var confirmReboot by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 8.dp,
            modifier = Modifier
                .padding(24.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kiosk Admin Console",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Close")
                    }
                }

                // Diagnostics card
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Device Diagnostics",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        DiagnosticRow(
                            "Kiosk State",
                            if (kioskStatus.isMaintenanceMode) "Maintenance (Unlocked)" else "Kiosk Active"
                        )
                        DiagnosticRow(
                            "Device Owner (DPC)",
                            if (kioskStatus.isDeviceOwner) "Provisioned" else "Not Provisioned"
                        )
                        DiagnosticRow(
                            "Lock Task Mode",
                            if (kioskStatus.isLockTaskModeActive) "Locked" else "Inactive"
                        )
                        val batteryText = if (kioskStatus.batteryPercent >= 0) {
                            "${kioskStatus.batteryPercent}% (${if (kioskStatus.isCharging) "Charging" else "On Battery"})"
                        } else {
                            "Unknown"
                        }
                        DiagnosticRow("Power", batteryText)
                    }
                }

                // Provisioning helper shown when running on a non-provisioned test device
                if (!kioskStatus.isDeviceOwner) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                        border = BorderStroke(1.dp, Color(0xFFFFB300))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Device Owner Not Yet Provisioned",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF5D4037)
                            )
                            Text(
                                text = "To enforce full Android Lock Task lockdown, run on a device with no accounts:",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF5D4037)
                            )
                            Text(
                                text = adbProvisioningCommand,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF212121)
                            )
                        }
                    }
                }

                if (statusBanner != null) {
                    Text(
                        text = statusBanner!!,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                HorizontalDivider()

                // Primary kiosk mode actions
                if (!kioskStatus.isMaintenanceMode) {
                    Button(
                        onClick = {
                            onExitKioskMode()
                            statusBanner = "Kiosk mode exited. System navigation and launcher restored."
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD84315))
                    ) {
                        Text("Exit Kiosk Mode (Unlock Device)", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onReenterKioskMode,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                    ) {
                        Text("Re-enter Kiosk Mode (Lock Device)", fontWeight = FontWeight.Bold)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenHomeLauncher,
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Android Home")
                    }
                    OutlinedButton(
                        onClick = onOpenSystemSettings,
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("System Settings")
                    }
                }

                if (kioskStatus.isDeviceOwner) {
                    if (!confirmReboot) {
                        OutlinedButton(
                            onClick = { confirmReboot = true },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Reboot Kiosk Device")
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { confirmReboot = false },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Cancel Reboot")
                            }
                            Button(
                                onClick = {
                                    val rebooted = onRebootDevice()
                                    if (!rebooted) {
                                        statusBanner = "Device reboot not permitted on this build."
                                        confirmReboot = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Confirm Reboot")
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Change Admin PIN section
                Text(
                    text = "Update Administrator PIN",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { input ->
                            if (input.length <= KioskPinAuthenticator.MAX_PIN_LENGTH && input.all { it.isDigit() }) {
                                newPinInput = input
                            }
                        },
                        label = { Text("New PIN (4–8 digits)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (onUpdatePin(newPinInput)) {
                                newPinInput = ""
                                statusBanner = "Administrator PIN updated successfully."
                            } else {
                                statusBanner = "PIN must be 4 to 8 numeric digits."
                            }
                        },
                        enabled = newPinInput.length >= KioskPinAuthenticator.MIN_PIN_LENGTH
                    ) {
                        Text("Save PIN")
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

private const val IDLE_TIMEOUT_BEFORE_WARNING_MS = 60_000L
private const val IDLE_WARNING_COUNTDOWN_SECONDS = 15
private const val PIN_DIALOG_AUTO_DISMISS_MS = 30_000L
private const val CONFIRMATION_AUTO_RESET_SECONDS = 12

@Preview(showBackground = true, widthDp = 1024, heightDp = 640)
@Composable
private fun KioskOrderingPreview() {
    TestKioskTheme {
        OrderingScreen(
            selectedCategory = MenuCategory.TACOS,
            cart = KioskCart().addItem(KioskMenuCatalog.items.first()),
            onSelectCategory = {},
            onAddItem = {},
            onRemoveItem = {},
            onCancelOrder = {},
            onPlaceOrder = {}
        )
    }
}
