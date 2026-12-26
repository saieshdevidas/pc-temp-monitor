package com.pctempmonitor.app.flavor

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.pctempmonitor.app.model.TelemetrySnapshot
import com.pctempmonitor.app.smarthome.GoogleHomeManager
import com.pctempmonitor.app.ui.LocalInstrumentColors
import com.pctempmonitor.app.ui.Space
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicBoolean

const val SHOW_REMOTE_URL_FIELD = false

fun onFlavorActivityCreated(activity: ComponentActivity) {
    GoogleHomeManager.init(activity)
}

// Production Google AdMob Unit IDs for PC Temp Monitor
private const val BANNER_AD_UNIT_ID = "ca-app-pub-5168467970466874/4168349131"
private const val REWARDED_AD_UNIT_ID = "ca-app-pub-5168467970466874/9357096632"

// One-time Google Play Billing product ID (priced at ₹50)
private const val PRO_PRODUCT_ID = "pro_unlock"
private const val BILLING_PREFS = "commercial_billing_prefs"

private val isProFlow = MutableStateFlow(false)
private val canRequestAdsFlow = MutableStateFlow(false)
private val adsInitialized = AtomicBoolean(false)
private var pendingStartCallback: (() -> Unit)? = null
private val showOptInDialog = MutableStateFlow(false)

@Volatile
private var cachedRewardedAd: RewardedAd? = null

@Volatile
private var rewardedLoading = false

fun isProUnlocked(context: Context): Boolean {
    val unlocked = context.getSharedPreferences(BILLING_PREFS, Context.MODE_PRIVATE).getBoolean("is_pro", false)
    isProFlow.value = unlocked
    return unlocked
}

private fun initializeAdsIfConsented(context: Context) {
    if (!canRequestAdsFlow.value) return
    if (adsInitialized.compareAndSet(false, true)) {
        MobileAds.initialize(context.applicationContext)
    }
    preloadStartAd(context)
}

private fun requestUmpConsent(activity: Activity) {
    val consentInfo = UserMessagingPlatform.getConsentInformation(activity)
    val params = ConsentRequestParameters.Builder().build()
    consentInfo.requestConsentInfoUpdate(
        activity,
        params,
        {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                canRequestAdsFlow.value = consentInfo.canRequestAds()
                if (canRequestAdsFlow.value) initializeAdsIfConsented(activity)
            }
        },
        {
            canRequestAdsFlow.value = consentInfo.canRequestAds()
            if (canRequestAdsFlow.value) initializeAdsIfConsented(activity)
        }
    )
    if (consentInfo.canRequestAds()) {
        canRequestAdsFlow.value = true
        initializeAdsIfConsented(activity)
    }
}

fun preloadStartAd(context: Context) {
    if (isProUnlocked(context) || !canRequestAdsFlow.value || cachedRewardedAd != null || rewardedLoading) return
    rewardedLoading = true
    RewardedAd.load(
        context.applicationContext,
        REWARDED_AD_UNIT_ID,
        AdRequest.Builder().build(),
        object : RewardedAdLoadCallback() {
            override fun onAdLoaded(ad: RewardedAd) {
                cachedRewardedAd = ad
                rewardedLoading = false
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                cachedRewardedAd = null
                rewardedLoading = false
            }
        }
    )
}

fun maybeShowStartAd(context: Context, onProceed: () -> Unit) {
    if (isProUnlocked(context) || !canRequestAdsFlow.value || cachedRewardedAd == null) {
        onProceed()
        return
    }
    pendingStartCallback = onProceed
    showOptInDialog.value = true
}

private fun showRewardedNow(activity: Activity, onProceed: () -> Unit) {
    val ad = cachedRewardedAd
    if (ad == null) {
        preloadStartAd(activity)
        onProceed()
        return
    }
    cachedRewardedAd = null
    var proceeded = false
    fun proceedOnce() {
        if (!proceeded) {
            proceeded = true
            preloadStartAd(activity)
            onProceed()
        }
    }
    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
        override fun onAdDismissedFullScreenContent() = proceedOnce()
        override fun onAdFailedToShowFullScreenContent(adError: AdError) = proceedOnce()
    }
    ad.show(activity) { proceedOnce() }
}

@Composable
fun FlavorTopBannerAd() {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val isPro by isProFlow.collectAsState()
    val canRequestAds by canRequestAdsFlow.collectAsState()
    val showDialog by showOptInDialog.collectAsState()

    LaunchedEffect(Unit) {
        isProUnlocked(ctx)
        if (!isProFlow.value && activity != null) {
            requestUmpConsent(activity)
        }
    }

    if (showDialog && activity != null) {
        AlertDialog(
            onDismissRequest = {
                showOptInDialog.value = false
                val cb = pendingStartCallback
                pendingStartCallback = null
                cb?.invoke()
            },
            title = { Text("Start live monitoring") },
            text = { Text("Watch a short optional ad, or continue directly. Pro (₹50 one-time) removes ads.") },
            confirmButton = {
                Button(onClick = {
                    showOptInDialog.value = false
                    val cb = pendingStartCallback ?: {}
                    pendingStartCallback = null
                    showRewardedNow(activity, cb)
                }) { Text("Watch ad") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showOptInDialog.value = false
                    val cb = pendingStartCallback
                    pendingStartCallback = null
                    cb?.invoke()
                }) { Text("Skip") }
            }
        )
    }

    if (isPro || !canRequestAds) return

    val adView = remember {
        AdView(ctx).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = BANNER_AD_UNIT_ID
            loadAd(AdRequest.Builder().build())
        }
    }

    DisposableEffect(adView) {
        onDispose { adView.destroy() }
    }

    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { adView }
    )
}

@Composable
fun FlavorSmartHomeSection(snapshot: TelemetrySnapshot?) {
    val ctx = LocalContext.current
    val inst = LocalInstrumentColors.current
    val activity = ctx as? Activity
    val prefs = remember { ctx.getSharedPreferences(BILLING_PREFS, Context.MODE_PRIVATE) }

    val isPro by isProFlow.collectAsState()
    var billingConnected by remember { mutableStateOf(false) }
    var billingMessage by remember { mutableStateOf<String?>(null) }
    var hasEverConnected by remember { mutableStateOf(prefs.getBoolean("has_ever_connected", false)) }

    LaunchedEffect(snapshot) {
        if (snapshot != null && !hasEverConnected) {
            hasEverConnected = true
            prefs.edit().putBoolean("has_ever_connected", true).apply()
        }
    }

    fun unlockPro() {
        isProFlow.value = true
        cachedRewardedAd = null
        prefs.edit().putBoolean("is_pro", true).apply()
        billingMessage = "Pro unlocked."
    }

    var billingClientRef by remember { mutableStateOf<BillingClient?>(null) }
    val billingClient = remember {
        val listener = PurchasesUpdatedListener { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
                purchases.forEach { p ->
                    if (p.products.contains(PRO_PRODUCT_ID) && p.purchaseState == Purchase.PurchaseState.PURCHASED) {
                        if (!p.isAcknowledged) {
                            val ack = AcknowledgePurchaseParams.newBuilder()
                                .setPurchaseToken(p.purchaseToken)
                                .build()
                            billingClientRef?.acknowledgePurchase(ack) {}
                        }
                        unlockPro()
                    }
                }
            }
        }
        BillingClient.newBuilder(ctx)
            .setListener(listener)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
            )
            .build().also { billingClientRef = it }
    }

    fun connectBilling() {
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                billingConnected = result.responseCode == BillingClient.BillingResponseCode.OK
                if (!billingConnected) return
                val params = QueryPurchasesParams.newBuilder()
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
                billingClient.queryPurchasesAsync(params) { r, purchases ->
                    if (r.responseCode == BillingClient.BillingResponseCode.OK) {
                        purchases.forEach { p ->
                            if (p.products.contains(PRO_PRODUCT_ID) && p.purchaseState == Purchase.PurchaseState.PURCHASED) {
                                if (!p.isAcknowledged) {
                                    val ack = AcknowledgePurchaseParams.newBuilder()
                                        .setPurchaseToken(p.purchaseToken)
                                        .build()
                                    billingClient.acknowledgePurchase(ack) {}
                                }
                                unlockPro()
                            }
                        }
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                billingConnected = false
            }
        })
    }

    DisposableEffect(Unit) {
        isProUnlocked(ctx)
        connectBilling()
        onDispose { billingClient.endConnection() }
    }

    fun launchProPurchase() {
        val act = activity ?: return
        if (!billingConnected) {
            billingMessage = "Connecting to Google Play. Tap again shortly."
            connectBilling()
            return
        }
        val prod = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRO_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(prod)).build()
        billingClient.queryProductDetailsAsync(params) { res, detailsResult ->
            val details = detailsResult.productDetailsList.firstOrNull()
            if (res.responseCode == BillingClient.BillingResponseCode.OK && details != null) {
                val flow = BillingFlowParams.newBuilder()
                    .setProductDetailsParamsList(
                        listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).build())
                    )
                    .build()
                val launchRes = billingClient.launchBillingFlow(act, flow)
                if (launchRes.responseCode != BillingClient.BillingResponseCode.OK) {
                    billingMessage = "Unable to open Google Play Billing (${launchRes.responseCode})."
                }
            } else {
                billingMessage = "Store unavailable (${res.responseCode}). Try again."
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
        if (!hasEverConnected && snapshot == null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, inst.hairline)
            ) {
                Column(
                    modifier = Modifier.padding(Space.lg),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)
                ) {
                    Text("Set up PC agent", style = MaterialTheme.typography.titleSmall)
                    Text("1. Download PcTempAgent.exe on your Windows PC.", style = MaterialTheme.typography.bodySmall, color = inst.mutedInk)
                    Text("2. Run as Administrator to display the QR code.", style = MaterialTheme.typography.bodySmall, color = inst.mutedInk)
                    Text("3. Keep phone and PC on the same Wi-Fi, then scan.", style = MaterialTheme.typography.bodySmall, color = inst.mutedInk)
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, inst.hairline),
                        onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/saieshdevidas/pc-temp-monitor/releases")))
                        }
                    ) {
                        Text("Download PC agent", color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        if (isPro) {
            val ghConnected by GoogleHomeManager.connected.collectAsState()
            val ghStatus by GoogleHomeManager.status.collectAsState()
            val ghRoomTemp by GoogleHomeManager.roomTempC.collectAsState()
            val ghAcName by GoogleHomeManager.acName.collectAsState()
            val ghAcIsOn by GoogleHomeManager.acIsOn.collectAsState()
            val ghAcTarget by GoogleHomeManager.acTargetTempC.collectAsState()
            val ghAcMin by GoogleHomeManager.acMinTempC.collectAsState()
            val ghAcMax by GoogleHomeManager.acMaxTempC.collectAsState()
            val ghDevices by GoogleHomeManager.deviceNames.collectAsState()
            var desiredTemp by remember(ghAcTarget) { mutableStateOf((ghAcTarget ?: 24).coerceIn(ghAcMin, ghAcMax)) }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, inst.hairline)
            ) {
                Column(
                    modifier = Modifier.padding(Space.lg),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)
                ) {
                    Text("Cooling fans", style = MaterialTheme.typography.titleSmall)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        RpmItem("CPU", snapshot?.cpuFanRpm)
                        RpmItem("GPU", snapshot?.gpuFanRpm)
                        RpmItem("Case", snapshot?.caseFanRpm)
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, inst.hairline)
            ) {
                Column(
                    modifier = Modifier.padding(Space.lg),
                    verticalArrangement = Arrangement.spacedBy(Space.md)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Room climate", style = MaterialTheme.typography.titleSmall)
                            if (ghConnected) {
                                Text(
                                    ghAcName ?: "Google Home linked",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = inst.mutedInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (ghConnected) {
                            Text(
                                ghRoomTemp?.let { String.format("%.1f°C", it) } ?: "--",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (!ghConnected) {
                        Button(
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            onClick = { GoogleHomeManager.requestConnect() }
                        ) { Text("Connect Google Home", maxLines = 1) }
                    } else {
                        if (ghAcName != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.sm)
                            ) {
                                val isOn = ghAcIsOn == true
                                if (isOn) {
                                    Button(
                                        modifier = Modifier.weight(1f).height(44.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        onClick = { GoogleHomeManager.setAcPower(true) }
                                    ) { Text("AC on", maxLines = 1) }
                                    OutlinedButton(
                                        modifier = Modifier.weight(1f).height(44.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, inst.hairline),
                                        onClick = { GoogleHomeManager.setAcPower(false) }
                                    ) { Text("AC off", maxLines = 1, color = MaterialTheme.colorScheme.onSurface) }
                                } else {
                                    OutlinedButton(
                                        modifier = Modifier.weight(1f).height(44.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, inst.hairline),
                                        onClick = { GoogleHomeManager.setAcPower(true) }
                                    ) { Text("AC on", maxLines = 1, color = MaterialTheme.colorScheme.onSurface) }
                                    Button(
                                        modifier = Modifier.weight(1f).height(44.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        ),
                                        onClick = { GoogleHomeManager.setAcPower(false) }
                                    ) { Text("AC off", maxLines = 1) }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    modifier = Modifier.height(44.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, inst.hairline),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    onClick = { desiredTemp = (desiredTemp - 1).coerceIn(ghAcMin, ghAcMax) }
                                ) { Text("−", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }

                                Text(
                                    text = "${desiredTemp}°C",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )

                                OutlinedButton(
                                    modifier = Modifier.height(44.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, inst.hairline),
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    onClick = { desiredTemp = (desiredTemp + 1).coerceIn(ghAcMin, ghAcMax) }
                                ) { Text("+", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }

                                Button(
                                    modifier = Modifier.height(44.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 18.dp),
                                    onClick = { GoogleHomeManager.setAcCoolTemp(desiredTemp) }
                                ) { Text("Set", maxLines = 1) }
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = inst.hairline)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (ghDevices.isNotEmpty()) "${ghDevices.size} devices linked" else "No devices found",
                                style = MaterialTheme.typography.labelSmall,
                                color = inst.mutedInk
                            )
                            Row {
                                TextButton(onClick = { GoogleHomeManager.refreshDevices() }) {
                                    Text("Sync", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(onClick = { GoogleHomeManager.requestConnect() }) {
                                    Text("Account", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                    if (ghStatus.isNotBlank() && ghStatus != "Connected") {
                        Text(ghStatus, style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
                    }
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, inst.hairline)
            ) {
                Column(
                    modifier = Modifier.padding(Space.lg),
                    verticalArrangement = Arrangement.spacedBy(Space.sm)
                ) {
                    Text("Pro (₹50 one-time)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Removes ads, adds live fan RPM, and connects Google Home AC and room temp.",
                        style = MaterialTheme.typography.bodySmall,
                        color = inst.mutedInk
                    )
                    Button(
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        onClick = { launchProPurchase() }
                    ) {
                        Text("Upgrade to Pro")
                    }
                    billingMessage?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
                    }
                }
            }
        }

        if (activity != null && UserMessagingPlatform.getConsentInformation(activity).privacyOptionsRequirementStatus ==
            com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        ) {
            TextButton(onClick = {
                UserMessagingPlatform.showPrivacyOptionsForm(activity) {}
            }) {
                Text("Ad privacy settings", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun RpmItem(label: String, rpm: Int?) {
    val inst = LocalInstrumentColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = inst.mutedInk)
        Text(
            rpm?.let { "$it RPM" } ?: "--",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
