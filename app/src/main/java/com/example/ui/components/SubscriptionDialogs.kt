package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.SubscriptionPlan
import com.example.data.remote.SubscriptionRepository
import com.example.ui.viewmodel.SubscriptionViewModel
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SubscriptionPaywallDialog(
    featureReason: String,
    userEmail: String?,
    subscriptionViewModel: SubscriptionViewModel,
    initialPlan: SubscriptionPlan = SubscriptionPlan.MONTHLY,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val entitlement by subscriptionViewModel.entitlementStatus.collectAsStateWithLifecycle()
    val billingInfo by subscriptionViewModel.billingInfo.collectAsStateWithLifecycle()
    val myRequests by subscriptionViewModel.myRequests.collectAsStateWithLifecycle()
    val isSubmitting by subscriptionViewModel.isSubmitting.collectAsStateWithLifecycle()
    val isPaystackBusy by subscriptionViewModel.isPaystackBusy.collectAsStateWithLifecycle()
    val feedback by subscriptionViewModel.feedbackMessage.collectAsStateWithLifecycle()
    val pendingCheckoutUrl by subscriptionViewModel.pendingCheckoutUrl.collectAsStateWithLifecycle()
    val pendingPaystackRef by subscriptionViewModel.pendingPaystackRef.collectAsStateWithLifecycle()
    val paystackBackendUrl by subscriptionViewModel.paystackBackendUrl.collectAsStateWithLifecycle()

    var selectedPlan by remember(initialPlan) { mutableStateOf(initialPlan) }
    var useUsdMethod by remember { mutableStateOf(true) }
    var paystackRefInput by remember(pendingPaystackRef) { mutableStateOf(pendingPaystackRef) }
    var senderBankInput by remember { mutableStateOf("OPay") }
    var senderNameInput by remember { mutableStateOf("") }
    var opayRefInput by remember { mutableStateOf("") }
    var lastSubmittedSummary by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(feedback) {
        if (!feedback.isNullOrBlank()) {
            Toast.makeText(context, feedback, Toast.LENGTH_LONG).show()
            subscriptionViewModel.clearFeedback()
        }
    }

    LaunchedEffect(pendingCheckoutUrl) {
        val url = pendingCheckoutUrl
        if (!url.isNullOrBlank()) {
            subscriptionViewModel.clearPendingCheckoutUrl()
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }.onFailure {
                Toast.makeText(context, "Could not open browser for Paystack checkout.", Toast.LENGTH_LONG).show()
            }
        }
    }

    val formatter = remember { NumberFormat.getIntegerInstance(Locale.Builder().setLanguage("en").setRegion("NG").build()) }
    val transferNote = "${subscriptionViewModel.userTransferCode}-${selectedPlan.id.uppercase()}"
    val hasBackendUrl = SubscriptionRepository.isValidHttpsBackendUrl(paystackBackendUrl)

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WorkspacePremium,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Block Master Pro",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close upgrade dialog")
                    }
                }

                if (entitlement.hasFullAccess) {
                    val expiryText = if (entitlement.isAdmin) {
                        "Verified Admin • Unlimited Full Access"
                    } else {
                        val sdf = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
                        "Active ${SubscriptionPlan.fromId(entitlement.activePlanId).label} until ${sdf.format(Date(entitlement.expiresAtMs))}"
                    }
                    Surface(
                        color = Color(0xFF10B981).copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = expiryText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color(0xFF10B981),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = featureReason.ifBlank { "Upgrade from Free to unlock all Pro features." },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Text(
                    text = "PRO UNLOCKS ALL OF THESE:",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    ProBenefitLine("Unlimited BlockMaster AI requests (Free limit: 3/day)")
                    ProBenefitLine("2D Architectural Drawing to exact 3D Wall Sync")
                    ProBenefitLine("Hands-free Live Voice AI Chat on site")
                    ProBenefitLine("Unlimited saved projects (Free limit: 2 projects)")
                }

                Text(
                    text = "STEP 1: CHOOSE PLAN ($ USD OR ₦ NAIRA)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SubscriptionPlan.entries.forEach { plan ->
                        val isSelected = selectedPlan == plan
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("plan_option_${plan.id}")
                                .clickable { selectedPlan = plan }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "${plan.label} (${plan.badgeText})",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    )
                                    Text(
                                        text = "${plan.durationDays} days full Pro access",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "${plan.priceUsdLabel} USD",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "or ₦${formatter.format(plan.priceNaira)}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "STEP 2: CHOOSE PAYMENT METHOD",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (useUsdMethod) {
                        Button(
                            onClick = { useUsdMethod = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pay_method_usd_tab"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Dollars ($ USD)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { useUsdMethod = false },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pay_method_opay_tab"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("OPay (₦ Naira)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { useUsdMethod = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pay_method_usd_tab"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Dollars ($ USD)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = { useUsdMethod = false },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pay_method_opay_tab"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("OPay (₦ Naira)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (useUsdMethod) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Instant USD Card / Apple Pay (Paystack)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Pay ${selectedPlan.priceUsdLabel} USD globally with Visa, Mastercard, American Express, or Apple Pay. Unlocks Pro immediately on ${userEmail ?: "your Google account"}.",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!hasBackendUrl) {
                                Text(
                                    text = "Note: Admin needs to open the Vercel Web App once (or save the Vercel URL in Admin Portal) to activate mobile USD checkout.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { subscriptionViewModel.startPaystackUsdCheckout(selectedPlan) },
                        enabled = !isPaystackBusy && hasBackendUrl,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("paystack_usd_pay_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isPaystackBusy) "Connecting to Paystack..." else "Pay ${selectedPlan.priceUsdLabel} USD Now (Instant Unlock)",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedTextField(
                        value = paystackRefInput,
                        onValueChange = { paystackRefInput = it },
                        label = { Text("Paystack Reference (Auto-filled after checkout)") },
                        placeholder = { Text("Paste reference if returning from browser") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("paystack_reference_input")
                    )

                    OutlinedButton(
                        onClick = { subscriptionViewModel.verifyPaystackPayment(paystackRefInput, silentIfPending = false) },
                        enabled = !isPaystackBusy && paystackRefInput.trim().length >= 6 && hasBackendUrl,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("verify_paystack_usd_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Verify Completed USD Payment", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Text(
                        text = "OPAY EASY BANK TRANSFER (NAIRA)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF065F46).copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Transfer from ANY Nigerian bank or wallet (GTBank, Access, Zenith, UBA, First Bank, Kuda, PalmPay, Moniepoint, OPay, or USSD) to:",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Recipient Bank: ${billingInfo.bankName}",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Account Name: ${billingInfo.accountName}",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (billingInfo.isAccountConfigured) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "OPay Account No. (Encrypted Sync)",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = billingInfo.accountNumber,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF10B981)
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("OPay Account", billingInfo.accountNumber))
                                        Toast.makeText(context, "OPay account copied!", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.testTag("copy_opay_account_button")
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy", fontSize = 12.sp)
                                }
                            }
                            Text(
                                text = "Amount to Send: ₦${formatter.format(selectedPlan.priceNaira)} • Put note: $transferNote",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = "OPay account number not yet published by Admin. Contact ${SubscriptionRepository.SUPPORT_EMAIL} to receive transfer details.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Text(
                    text = "STEP 3: SUBMIT RECEIPT SO ADMIN VERIFIES YOU",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = "Select or type the bank/app you transferred from:",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("OPay", "GTBank", "Access", "Kuda").forEach { bankPreset ->
                        FilterChip(
                            selected = senderBankInput.equals(bankPreset, ignoreCase = true),
                            onClick = { senderBankInput = bankPreset },
                            label = { Text(bankPreset, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = senderBankInput,
                    onValueChange = { senderBankInput = it },
                    label = { Text("Your Bank / Wallet Used") },
                    placeholder = { Text("e.g. OPay, GTBank, Zenith, UBA, PalmPay") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sender_bank_input")
                )

                OutlinedTextField(
                    value = senderNameInput,
                    onValueChange = { senderNameInput = it },
                    label = { Text("Account Sender Name") },
                    placeholder = { Text("e.g. Tunde Balogun") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("opay_sender_name_input")
                )

                OutlinedTextField(
                    value = opayRefInput,
                    onValueChange = { opayRefInput = it },
                    label = { Text("Transaction Ref / NIP Session ID") },
                    placeholder = { Text("e.g. 0000132612... or OPay Ref") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("opay_reference_input")
                )

                Button(
                    onClick = {
                        val cleanBank = senderBankInput.trim().ifBlank { "Bank Transfer" }
                        val cleanSender = senderNameInput.trim()
                        val combinedSender = "$cleanSender • $cleanBank".take(100)
                        val cleanRef = opayRefInput.trim()
                        lastSubmittedSummary =
                            "Plan: ${selectedPlan.label} (₦${formatter.format(selectedPlan.priceNaira)})\n" +
                            "Google Email: ${userEmail ?: "N/A"}\n" +
                            "Bank Used: $cleanBank\n" +
                            "Sender Name: $cleanSender\n" +
                            "Transfer Ref / Session ID: $cleanRef\n" +
                            "Note Code: $transferNote"
                        subscriptionViewModel.submitOpayPaymentProof(selectedPlan, combinedSender, cleanRef)
                        senderNameInput = ""
                        opayRefInput = ""
                    },
                    enabled = !isSubmitting && senderNameInput.trim().length >= 2 && opayRefInput.trim().length >= 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("submit_opay_proof_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (isSubmitting) "Submitting..." else "I Have Sent Money — Verify Me")
                }

                if (!lastSubmittedSummary.isNullOrBlank()) {
                    val waNumberDigits = billingInfo.whatsappNumber.filter { it.isDigit() }
                    OutlinedButton(
                        onClick = {
                            val msg = "Hello AJO, I just sent Naira payment to your OPay account for Block Master Pro:\n\n$lastSubmittedSummary"
                            val intent = if (waNumberDigits.length >= 10) {
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://wa.me/$waNumberDigits?text=${Uri.encode(msg)}")
                                )
                            } else {
                                Intent(
                                    Intent.ACTION_SENDTO,
                                    Uri.parse("mailto:${SubscriptionRepository.SUPPORT_EMAIL}?subject=${Uri.encode("OPay Pro Verification (${selectedPlan.label})")}&body=${Uri.encode(msg)}")
                                )
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (waNumberDigits.length >= 10) "Notify Admin on WhatsApp Now" else "Send Proof Receipt via Email")
                    }
                }

                    val latestReq = myRequests.firstOrNull()
                    if (latestReq != null) {
                        Text(
                            text = "Last request (${latestReq.planId.uppercase()} • ${latestReq.paymentRef}): ${latestReq.status.uppercase()}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (latestReq.status == "approved") Color(0xFF10B981) else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProBenefitLine(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = Color(0xFF10B981),
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun AdminSubscriptionManagerDialog(
    subscriptionViewModel: SubscriptionViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val billingInfo by subscriptionViewModel.billingInfo.collectAsStateWithLifecycle()
    val paystackBackendUrl by subscriptionViewModel.paystackBackendUrl.collectAsStateWithLifecycle()
    val requests by subscriptionViewModel.adminRequests.collectAsStateWithLifecycle()
    val isSubmitting by subscriptionViewModel.isSubmitting.collectAsStateWithLifecycle()
    val feedback by subscriptionViewModel.feedbackMessage.collectAsStateWithLifecycle()

    var paystackUrlInput by remember(paystackBackendUrl) { mutableStateOf(paystackBackendUrl) }
    var opayAccountInput by remember(billingInfo.accountNumber) { mutableStateOf(billingInfo.accountNumber) }
    var opayNameInput by remember(billingInfo.accountName) { mutableStateOf(billingInfo.accountName) }
    var opayWaInput by remember(billingInfo.whatsappNumber) { mutableStateOf(billingInfo.whatsappNumber) }

    var manualUid by remember { mutableStateOf("") }
    var manualPlan by remember { mutableStateOf(SubscriptionPlan.MONTHLY) }
    var manualRef by remember { mutableStateOf("OPAY_DIRECT_OK") }

    LaunchedEffect(feedback) {
        if (!feedback.isNullOrBlank()) {
            Toast.makeText(context, feedback, Toast.LENGTH_LONG).show()
            subscriptionViewModel.clearFeedback()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Admin • OPay Verifications",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close admin dialog")
                    }
                }

                Text(
                    text = "Only visible to verified admin akinyemijoseph2947080@gmail.com. Approving unlocks Pro subscription features only (never admin access).",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = "1. MY OPAY RECEIVING ACCOUNT (AES-256 ENCRYPTED)",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = "Anyone can transfer from any Nigerian bank or wallet app into your OPay account. Saved encrypted with AES-256-GCM + Android Keystore — raw numbers are never stored in plaintext.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = opayAccountInput,
                    onValueChange = { opayAccountInput = it.filter { ch -> ch.isDigit() }.take(10) },
                    label = { Text("10-Digit OPay Account Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = opayNameInput,
                    onValueChange = { opayNameInput = it },
                    label = { Text("OPay Account Holder Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = opayWaInput,
                    onValueChange = { opayWaInput = it },
                    label = { Text("WhatsApp Alert Number (Optional, e.g. +234...)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        subscriptionViewModel.saveBillingConfig(
                            bankName = "OPay (OPay Digital Services Ltd / Paycom)",
                            accountNumber = opayAccountInput,
                            accountName = opayNameInput,
                            whatsappNumber = opayWaInput
                        )
                    },
                    enabled = !isSubmitting && opayAccountInput.length == 10 && opayNameInput.trim().length >= 2,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Encrypted OPay Details")
                }

                HorizontalDivider()

                val pending = requests.filter { it.status == "pending" }
                Text(
                    text = "2. PENDING OPAY TRANSFERS (${pending.size})",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                if (pending.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No pending OPay transfers waiting for verification right now.",
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    pending.forEach { req ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "${req.senderName} (${req.userEmail})",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${req.planId.uppercase()} (₦${req.amountNaira}) • OPay Ref: ${req.paymentRef}",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "UID: ${req.userId}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { subscriptionViewModel.approveRequest(req) },
                                        enabled = !isSubmitting,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Approve Pro", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { subscriptionViewModel.rejectRequest(req.id) },
                                        enabled = !isSubmitting,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Reject", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = "3. DIRECT PRO ACTIVATION BY USER UID",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                OutlinedTextField(
                    value = manualUid,
                    onValueChange = { manualUid = it },
                    label = { Text("User Firebase UID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SubscriptionPlan.entries.forEach { plan ->
                        FilterChip(
                            selected = manualPlan == plan,
                            onClick = { manualPlan = plan },
                            label = { Text("${plan.id.replaceFirstChar { it.uppercase() }} ₦${plan.priceNaira}", fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = manualRef,
                    onValueChange = { manualRef = it },
                    label = { Text("OPay Receipt / Reference") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        subscriptionViewModel.adminGrantProByUid(manualUid, manualPlan, manualRef)
                        manualUid = ""
                    },
                    enabled = !isSubmitting && manualUid.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Activate ${manualPlan.label} (Non-Admin)")
                }

                HorizontalDivider()

                Text(
                    text = "4. PAYSTACK USD WEB BACKEND URL",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Auto-filled when you open the deployed Vercel web app as Admin, or paste your Vercel https:// URL below to sync USD checkout to Android.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = paystackUrlInput,
                    onValueChange = { paystackUrlInput = it },
                    label = { Text("Vercel Backend URL") },
                    placeholder = { Text("https://your-project.vercel.app") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_paystack_url_input")
                )
                Button(
                    onClick = { subscriptionViewModel.savePaystackBackendUrl(paystackUrlInput) },
                    enabled = !isSubmitting && SubscriptionRepository.isValidHttpsBackendUrl(paystackUrlInput),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("save_paystack_url_button")
                ) {
                    Text("Save Paystack Backend URL")
                }
            }
        }
    }
}

@Composable
fun WelcomePlansDialog(
    onSubscribe: (SubscriptionPlan) -> Unit,
    onContinueFree: () -> Unit
) {
    var selectedPlan by remember { mutableStateOf(SubscriptionPlan.MONTHLY) }
    val formatter = remember {
        NumberFormat.getIntegerInstance(Locale.Builder().setLanguage("en").setRegion("NG").build())
    }

    Dialog(onDismissRequest = onContinueFree) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WorkspacePremium,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Column {
                            Text(
                                text = "Choose Your Plan",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Start free or unlock full Block Master Pro",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onContinueFree,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("welcome_plans_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close and continue with free plan"
                        )
                    }
                }

                // Free Plan Details Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "FREE PLAN",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "₦0 / forever",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        ProBenefitLine("Full 9\", 6\" & 4\" block + Naira BOQ calculator")
                        ProBenefitLine("Interactive 3D Wall Visualizer")
                        ProBenefitLine("Up to 3 BlockMaster AI chats per day")
                        ProBenefitLine("Save up to 2 projects")
                    }
                }

                // Pro Plans Section (Weekly / Monthly / Yearly)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "BLOCK MASTER PRO",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "All Features Unlocked",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF10B981)
                            )
                        }

                        ProBenefitLine("Unlimited BlockMaster AI requests every day")
                        ProBenefitLine("2D Architectural Drawing to 3D Model Sync")
                        ProBenefitLine("Hands-Free Live Voice AI Chat on site")
                        ProBenefitLine("Unlimited saved projects & cloud sync")

                        Spacer(modifier = Modifier.height(2.dp))

                        Text(
                            text = "Select a Pro billing cycle:",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        SubscriptionPlan.entries.forEach { plan ->
                            val isSelected = selectedPlan == plan
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("welcome_plan_option_${plan.id}")
                                    .clickable { selectedPlan = plan }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "${plan.label} (${plan.badgeText})",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            text = "${plan.durationDays} days • Card/USD or OPay",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "${plan.priceUsdLabel} USD",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.5.sp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "or ₦${formatter.format(plan.priceNaira)}",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = { onSubscribe(selectedPlan) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("welcome_plans_subscribe_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WorkspacePremium,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Subscribe • ${selectedPlan.priceUsdLabel} USD / ₦${formatter.format(selectedPlan.priceNaira)}",
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onContinueFree,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("welcome_plans_free_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = "Continue with Free Plan",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

