package com.example.atomops

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.example.atomops.dialogs.NetworkErrorBottomSheet

object NetworkUtils {

    /** Returns true if the device has an active network with real internet capability. */
    fun isInternetAvailable(context: Context): Boolean {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false

        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false

        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Core helper. Shows the error sheet only if there's no internet.
     * @return true if internet is available, false if the dialog was shown.
     */
    fun checkInternetOrShowDialog(
        context: Context,
        fragmentManager: FragmentManager,
        onRetry: () -> Unit
    ): Boolean {
        if (isInternetAvailable(context)) return true

        // Avoid stacking duplicate dialogs or crashing after onSaveInstanceState
        val alreadyShowing =
            fragmentManager.findFragmentByTag(NetworkErrorBottomSheet.TAG) != null
        if (!alreadyShowing && !fragmentManager.isStateSaved) {
            NetworkErrorBottomSheet(onRetry)
                .show(fragmentManager, NetworkErrorBottomSheet.TAG)
        }
        return false
    }
}

/** Use inside an Activity */
fun FragmentActivity.checkInternet(onRetry: () -> Unit): Boolean =
    NetworkUtils.checkInternetOrShowDialog(this, supportFragmentManager, onRetry)

/** Use inside a Fragment */
fun Fragment.checkInternet(onRetry: () -> Unit): Boolean =
    NetworkUtils.checkInternetOrShowDialog(requireContext(), parentFragmentManager, onRetry)