package com.example.atomops.networking

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.atomops.AtomOpsApp
import com.example.atomops.Constants
import com.example.atomops.activities.LoginAct
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Any 401 from an API call -> clear the session and open the Login screen
 * (every other screen is closed, so Back can't return to them).
 *
 * Login and refresh-token calls are skipped: a wrong password also answers 401
 * and must stay on the Login screen with its own message.
 */
class SessionExpiredInterceptor(private val context: Context) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.code == 401 && !isAuthCall(request.url.encodedPath)) {
            goToLogin()
        }
        return response   // the screen still gets the 401; its dialog is closed with the activity
    }

    private fun isAuthCall(path: String): Boolean =
        path.contains("user-iam/v1/login") || path.contains("refreshToken")

    private fun goToLogin() {
        // several calls can fail with 401 at the same moment: open Login only once
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (now - lastRedirect < 3000) return
            lastRedirect = now
        }

        // end the session, keep "Remember me" user id / password
        AtomOpsApp.savePreferences(Constants.ISLOGIN, "false")
        AtomOpsApp.savePreferences(Constants.JWTTOKEN, "")
        AtomOpsApp.savePreferences(Constants.REFRESH, "")

        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, "Session expired. Please log in again.", Toast.LENGTH_LONG).show()
            val intent = Intent(context, LoginAct::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            context.startActivity(intent)
        }
    }

    companion object {
        private val lock = Any()
        @Volatile private var lastRedirect = 0L
    }
}