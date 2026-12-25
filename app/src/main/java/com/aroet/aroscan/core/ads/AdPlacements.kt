package com.aroet.aroscan.core.ads

import android.app.Activity
import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aroet.aroscan.R

private fun hasValidatedInternet(context: Context): Boolean {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

@Composable
fun rememberAdNetworkAvailable(): Boolean {
    val context = LocalContext.current.applicationContext
    var available by remember(context) { mutableStateOf(hasValidatedInternet(context)) }
    val manager = remember(context) {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }
    DisposableEffect(manager, context) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun refresh() { available = hasValidatedInternet(context) }
            override fun onAvailable(network: Network) = refresh()
            override fun onLost(network: Network) = refresh()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = refresh()
        }
        runCatching { manager?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager?.unregisterNetworkCallback(callback) } }
    }
    return available
}

/** Compact or adaptive banner that can reserve its final height while an eligible request loads. */
@Composable
fun AroBannerAd(
    modifier: Modifier = Modifier,
    reserveSpaceWhileLoading: Boolean = false,
    compact: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val adsReady by AroAdsConsent.canRequestAds.collectAsState()
    val networkAvailable = rememberAdNetworkAvailable()
    if (!adsReady || !networkAvailable) return
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
        val widthDp = this.maxWidth.value.toInt().coerceAtLeast(1)
        val compactBannerFits = compact && widthDp >= 320
        var loaded by remember(context, widthDp, compactBannerFits) { mutableStateOf(false) }
        var failedToLoad by remember(context, widthDp, compactBannerFits) { mutableStateOf(false) }
        @Suppress("DEPRECATION")
        val adSize = remember(context, widthDp, compactBannerFits) {
            if (compactBannerFits) AdSize.BANNER
            else AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp)
        }
        val adWidthDp = if (compactBannerFits) 320 else widthDp
        val adView = remember(context, widthDp, compactBannerFits) {
            AdView(context).apply {
                adUnitId = context.getString(R.string.admob_banner_ad_unit_id)
                setAdSize(adSize)
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        failedToLoad = false
                        loaded = true
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        loaded = false
                        failedToLoad = true
                        android.util.Log.e("AroBannerAd", "Banner ad failed to load: ${error.message} (code ${error.code})")
                    }
                }
            }
        }
        LaunchedEffect(adView) {
            withContext(Dispatchers.Main) { adView.loadAd(AdRequest.Builder().build()) }
        }
        DisposableEffect(adView, lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> adView.resume()
                    Lifecycle.Event.ON_PAUSE -> adView.pause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                adView.pause()
                adView.destroy()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(
                    if (loaded || (reserveSpaceWhileLoading && !failedToLoad)) {
                        adSize.height.dp + if (reserveSpaceWhileLoading && !compact) 8.dp else 0.dp
                    } else {
                        0.dp
                    }
                ),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            if (loaded) {
                AndroidView(
                    factory = { adView },
                    modifier = Modifier
                        .width(adWidthDp.dp)
                        .height(adSize.height.dp)
                )
            }
        }
    }
}

/** Native ad card for document browsing. Failed requests leave no rendered ad view. */
@Composable
fun AroInlineNativeAd(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val context = LocalContext.current
    val adsReady by AroAdsConsent.canRequestAds.collectAsState()
    val networkAvailable = rememberAdNetworkAvailable()
    if (!adsReady || !networkAvailable) return
    val surfaceColor = (if (compact) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface).toArgb()
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val primaryColor = MaterialTheme.colorScheme.primary.toArgb()
    val outlineColor = MaterialTheme.colorScheme.outlineVariant.toArgb()
    var nativeAd by remember { mutableStateOf<NativeAd?>(null) }

    LaunchedEffect(context, adsReady) {
        if (!adsReady) return@LaunchedEffect
        withContext(Dispatchers.Main) {
            val loader = AdLoader.Builder(context, context.getString(R.string.admob_native_ad_unit_id))
                .forNativeAd { ad ->
                    nativeAd?.destroy()
                    nativeAd = ad
                }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        nativeAd = null
                    }
                })
                .build()
            loader.loadAd(AdRequest.Builder().build())
        }
    }
    DisposableEffect(nativeAd) {
        onDispose { nativeAd?.destroy() }
    }

    val ad = nativeAd ?: return
    AndroidView(
        modifier = if (compact) {
            modifier.fillMaxWidth().padding(vertical = 4.dp)
        } else {
            modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
        },
        factory = {
            createNativeAdView(context, ad, surfaceColor, onSurfaceColor, secondaryColor, primaryColor, outlineColor, compact)
        },
        update = { view -> bindNativeAdView(view, ad) }
    )
}

private fun createNativeAdView(
    context: Context,
    ad: NativeAd,
    surfaceColor: Int,
    onSurfaceColor: Int,
    secondaryColor: Int,
    primaryColor: Int,
    outlineColor: Int,
    compact: Boolean
): NativeAdView {
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).toInt()
    val root = NativeAdView(context).apply {
        if (compact) {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(surfaceColor)
                setStroke(dp(1), outlineColor)
                cornerRadius = dp(16).toFloat()
            }
            clipToOutline = true
        } else {
            setBackgroundColor(surfaceColor)
        }
        val horizontalPadding = if (compact) 12 else 16
        val verticalPadding = if (compact) 12 else 14
        setPadding(dp(horizontalPadding), dp(verticalPadding), dp(horizontalPadding), dp(verticalPadding))
        layoutParams = android.view.ViewGroup.LayoutParams(-1, -2)
    }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = FrameLayout.LayoutParams(-1, -2)
    }
    val topRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val adLabel = TextView(context).apply {
        text = "Ad"
        textSize = 11f
        setTextColor(primaryColor)
        setPadding(dp(6), dp(2), dp(6), dp(2))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(surfaceColor)
            setStroke(dp(1), primaryColor)
            cornerRadius = dp(4).toFloat()
        }
    }
    topRow.addView(adLabel, LinearLayout.LayoutParams(-2, -2))
    topRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
    content.addView(topRow)

    val headline = TextView(context).apply {
        textSize = if (compact) 14f else 16f
        setTextColor(onSurfaceColor)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        maxLines = 2
        setPadding(0, dp(8), 0, 0)
    }
    content.addView(headline)
    val body = TextView(context).apply {
        textSize = if (compact) 12f else 13f
        setTextColor(secondaryColor)
        maxLines = 2
        setPadding(0, dp(4), 0, 0)
    }
    content.addView(body)
    val callToAction = TextView(context).apply {
        textSize = 13f
        setTextColor(AndroidColor.WHITE)
        gravity = Gravity.CENTER
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(primaryColor)
            cornerRadius = dp(8).toFloat()
        }
        setPadding(dp(16), 0, dp(16), 0)
    }
    val ctaParams = LinearLayout.LayoutParams(-2, dp(if (compact) 36 else 40)).apply {
        topMargin = dp(if (compact) 8 else 10)
        gravity = Gravity.END
    }
    content.addView(callToAction, ctaParams)
    root.addView(content)
    root.headlineView = headline
    root.bodyView = body
    root.callToActionView = callToAction
    bindNativeAdView(root, ad)
    return root
}

private fun bindNativeAdView(view: NativeAdView, ad: NativeAd) {
    (view.headlineView as? TextView)?.text = ad.headline
    (view.bodyView as? TextView)?.apply {
        text = ad.body.orEmpty()
        visibility = if (ad.body.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    (view.callToActionView as? TextView)?.apply {
        text = ad.callToAction.orEmpty()
        visibility = if (ad.callToAction.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    view.setNativeAd(ad)
}

/** Preloaded, low-frequency interstitial shown only after the user leaves a saved document. */
object AroInterstitialAds {
    private var cachedAd: InterstitialAd? = null
    private var loading = false
    private var lastShownAt = 0L
    private const val COOLDOWN_MILLIS = 15 * 60 * 1000L

    fun preload(context: Context) {
        if (!AroAdsConsent.canRequestAds.value || !hasValidatedInternet(context) || loading || cachedAd != null) return
        loading = true
        InterstitialAd.load(
            context.applicationContext,
            context.applicationContext.getString(R.string.admob_interstitial_ad_unit_id),
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    cachedAd = ad
                    loading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    cachedAd = null
                    loading = false
                }
            }
        )
    }

    fun showAfterSavedDocument(activity: Activity, onContinue: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        val ad = cachedAd
        if (!AroAdsConsent.canRequestAds.value || !hasValidatedInternet(activity) || activity.isFinishing || activity.isDestroyed) {
            cachedAd = null
            onContinue()
            return
        }
        if (ad == null ||
            (lastShownAt > 0L && now - lastShownAt < COOLDOWN_MILLIS)
        ) {
            onContinue()
            preload(activity.applicationContext)
            return
        }

        cachedAd = null
        var continued = false
        fun continueOnce() {
            if (continued) return
            continued = true
            onContinue()
            preload(activity.applicationContext)
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() { lastShownAt = SystemClock.elapsedRealtime() }
            override fun onAdDismissedFullScreenContent() = continueOnce()
            override fun onAdFailedToShowFullScreenContent(error: com.google.android.gms.ads.AdError) = continueOnce()
        }
        runCatching { ad.show(activity) }.onFailure { continueOnce() }
    }
}
