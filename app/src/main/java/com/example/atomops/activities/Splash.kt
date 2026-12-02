package com.example.atomops.activities

import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.VideoView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.example.atomops.AppProgressDialog
import com.example.atomops.AtomOpsApp
import com.example.atomops.Constants
import com.example.atomops.R
import com.example.atomops.models.TokenMod
import com.example.atomops.networking.ApiClient
import com.example.atomops.networking.ServiceInterface
import com.example.atomops.utils.Utils
import kotlinx.coroutines.launch

class Splash : AppCompatActivity() {
    val appprogress: AppProgressDialog by lazy { AppProgressDialog(this) }

    // completion + tap can both fire -> navigate only once
    private var navigated = false

    private fun ShowDailog(){
        if(!isFinishing && !appprogress.isShowing){
            appprogress.show()
        }
    }
    private fun DismissDialog(){
        if(appprogress.isShowing){
            appprogress.dismiss()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_splash)

        // Fullscreen (replaces deprecated FLAG_FULLSCREEN): hide status + navigation bars
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val videoView = findViewById<VideoView>(R.id.videoView)

        // Silent: don't take audio focus, so music/other apps keep playing
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            videoView.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
        }

        // Points to res/raw/splashvideo.mp4
        val uri = Uri.parse("android.resource://$packageName/" + R.raw.splashvideo)
        videoView.setVideoURI(uri)

        videoView.setOnPreparedListener { mp ->
            mp.setVolume(0f, 0f)      // mute the video
            mp.isLooping = false
            videoView.start()
        }

        videoView.setOnCompletionListener {
            goToMainActivity()
        }

        // If the video can't play, don't get stuck on splash
        videoView.setOnErrorListener { _, _, _ ->
            goToMainActivity()
            true
        }

        // Optional: skip on tap
        videoView.setOnClickListener {
            goToMainActivity()
        }
    }

    private fun goToMainActivity() {
        if (navigated) return
        navigated = true

        if(AtomOpsApp.getPreferences(Constants.ISLOGIN,"false").equals("true")){
            reReshToken()
        } else {
            openLogin()
        }
    }

    private fun openLogin() {
        startActivity(Intent(this@Splash, LoginAct::class.java))
        finish()
    }

    private fun reReshToken() {
        lifecycleScope.launch {
            ShowDailog()
            try {
                val response = ApiClient.getRetrofitclient()
                    .create(ServiceInterface::class.java)
                    .refreshToken(TokenMod(AtomOpsApp.getPreferences(Constants.REFRESH, "")))

                if (response.isSuccessful) {
                    // TODO: save the new access token from response.body() here, e.g.
                    // AtomOpsApp.savePreferences(Constants.JWTTOKEN, response.body()?.data?.accessToken.orEmpty())
                    DismissDialog()
                    startActivity(Intent(this@Splash, Dashboard::class.java))
                    finish()
                } else if (response.code() == 401 || response.code() == 403) {
                    // Refresh token is invalid, so retrying won't help. Go to login.
                    DismissDialog()
                    openLogin()
                } else {
                    DismissDialog()
                    showRetryDialog("Error(${response.code()})", Utils.getHttpErrorMessage(response.code(),""))
                }
            } catch (e: Exception) {
                DismissDialog()
                showRetryDialog("Error", Utils.getErrorMessage(e))
            }
        }
    }

    private fun showRetryDialog(title: String, message: String) {
        if (isFinishing || isDestroyed) return
        Utils.showDialog(
            this, title, message,
            "Retry", "Login Again", R.drawable.ic_baseline_error_24,
            { reReshToken() },   // user chooses to retry, so no automatic loop
            { openLogin() }
        )
    }

    override fun onDestroy() {
        DismissDialog()   // avoid "window leaked" crash
        super.onDestroy()
    }
}