package com.aroet.aroscan.core.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Collects UMP consent before any Google Mobile Ads request is made. */
object AroAdsConsent {
    private val _canRequestAds = MutableStateFlow(false)
    val canRequestAds: StateFlow<Boolean> = _canRequestAds

    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired

    private var sdkInitializationStarted = false
    private var sdkInitialized = false
    private var consentRequestInProgress = false
    private val pendingReadyCallbacks = mutableListOf<() -> Unit>()

    fun activityFrom(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    fun gatherConsent(activity: Activity, onComplete: () -> Unit = {}) {
        if (consentRequestInProgress) return
        consentRequestInProgress = true
        val information = UserMessagingPlatform.getConsentInformation(activity)
        val parameters = ConsentRequestParameters.Builder().build()
        information.requestConsentInfoUpdate(
            activity,
            parameters,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    consentRequestInProgress = false
                    refreshStatus(information)
                    initializeAdsIfAllowed(activity.applicationContext, onComplete)
                }
            },
            {
                consentRequestInProgress = false
                // UMP can still allow requests based on a valid decision from a prior session.
                refreshStatus(information)
                initializeAdsIfAllowed(activity.applicationContext, onComplete)
            }
        )
    }

    fun showPrivacyOptions(activity: Activity, onComplete: () -> Unit = {}) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            val information = UserMessagingPlatform.getConsentInformation(activity)
            refreshStatus(information)
            initializeAdsIfAllowed(activity.applicationContext, onComplete)
        }
    }

    private fun refreshStatus(information: ConsentInformation) {
        _canRequestAds.value = information.canRequestAds()
        _privacyOptionsRequired.value =
            information.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    private fun initializeAdsIfAllowed(context: Context, onReady: () -> Unit) {
        if (!_canRequestAds.value) return
        if (sdkInitialized) {
            onReady()
            return
        }
        pendingReadyCallbacks += onReady
        if (sdkInitializationStarted) return
        sdkInitializationStarted = true
        MobileAds.initialize(context.applicationContext) {
            sdkInitialized = true
            val callbacks = pendingReadyCallbacks.toList()
            pendingReadyCallbacks.clear()
            callbacks.forEach { it() }
        }
    }
}
