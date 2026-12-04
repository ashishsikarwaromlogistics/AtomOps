package com.example.atomops.activities

import android.app.ProgressDialog
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import com.example.atomops.AppProgressDialog
import com.example.atomops.AtomOpsApp
import com.example.atomops.Constants
import com.example.atomops.R
import com.example.atomops.database.daos.AcessBranchesDao
import com.example.atomops.databinding.ActivityLoginBinding
import com.example.atomops.models.login.DeviceInfo
import com.example.atomops.models.login.LoginMod
import com.example.atomops.networking.ApiClient
import com.example.atomops.networking.ServiceInterface
import com.example.atomops.utils.JwtDecoder
import com.example.atomops.utils.Utils
import kotlinx.coroutines.launch
import org.json.JSONObject

class LoginAct : BaseActivity() {
    lateinit var binding: ActivityLoginBinding
    lateinit var pd: ProgressDialog
    val appprogress: AppProgressDialog by lazy { AppProgressDialog(this) }
    private fun ShowDailog(){
        if(!appprogress.isShowing){
            appprogress.show()
        }
    }
    private fun DismissDialog(){
        if(appprogress.isShowing){
            appprogress.dismiss()
        }
    }
    lateinit var dao: AcessBranchesDao

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding= DataBindingUtil.setContentView(this,R.layout.activity_login)
        dao = (application as AtomOpsApp).database.acessBranchesDao()
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())

            // Bottom padding uses whichever is larger: the nav bar
            // or the keyboard, so content isn't hidden behind either.
            v.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                maxOf(systemBars.bottom, imeInsets.bottom)
            )
            insets
        }
        pd= ProgressDialog(this)

        if(AtomOpsApp.getPreferences(Constants.REMEMBER,"").equals("Y")){
            binding.etUserId.setText(AtomOpsApp.getPreferences(Constants.USERID,""))
            binding.etPassword.setText(AtomOpsApp.getPreferences(Constants.EMP_PASS,""))
        }

        binding.btnLogin.setOnClickListener {
            val userId = binding.etUserId.text.toString().trim()
            val password = binding.etPassword.text.toString()

            if (userId.isEmpty() || password.isEmpty()) {
                validateCred()
            } else {
                doLogin(userId, password)
            }
        }
    }

    private fun doLogin(userId: String, password: String) {
        lifecycleScope.launch {
            ShowDailog()
            val deviceinfo= DeviceInfo(Utils.getDeviceIMEI(this@LoginAct),"Scanner", Utils.getLocalIpAddress(),"Android")
            val mod= LoginMod(deviceinfo, password = password, username = userId)
            try {
                val resp= ApiClient.getRetrofitclient().create(ServiceInterface::class.java).Login(mod)
                DismissDialog()

                if (resp!!.isSuccessful) {
                    val body = resp?.body()
                    val data = body?.data
                    if (body?.status == "success" && data != null) {

                        val branchlist=data.user.accessBranchCodes
                        dao.deleteAll()
                        for(i in branchlist){
                            dao.insert(com.example.atomops.database.tables.AcessBranches(branch = i))
                        }

                        val token = "${data.tokenType.trim()} ${data.accessToken}"
                        val payload = JwtDecoder.decodePayload(token)

                        if (payload != null) {
                            val companyCode = payload.optInt("companyCode")
                            val branchCode = payload.optString("branchCode")
                            val companyId = payload.optString("companyId")
                            val tokenUserId = payload.optString("userId")
                            val username = payload.optString("sub")
                            val emailId = payload.optString("emailId")
                            val tokenType = payload.optString("type")
                            val allIndia = payload.optBoolean("allIndia")
                            val issuedAt = payload.optLong("iat")
                            val expiry = payload.optLong("exp")

                            AtomOpsApp.savePreferences(Constants.BCODE,branchCode)
                            AtomOpsApp.savePreferences(Constants.BNAME,"")
                            AtomOpsApp.savePreferences(Constants.COMP_CODE,companyCode.toString())

                            Log.d("JWT", "Company Code: $companyCode")
                            Log.d("JWT", "Branch Code: $branchCode")
                            Log.d("JWT", "Company ID: $companyId")
                            Log.d("JWT", "User ID: $tokenUserId")
                            Log.d("JWT", "Username: $username")
                            Log.d("JWT", "Email: $emailId")
                            Log.d("JWT", "Token Type: $tokenType")
                            Log.d("JWT", "All India: $allIndia")
                            Log.d("JWT", "Issued At: $issuedAt")
                            Log.d("JWT", "Expiry: $expiry")
                        }

                        // Loader code: employee code for employees, external ref for others
                        try {
                            if(data.user.userCategory.equals("EMPLOYEE"))
                                AtomOpsApp.savePreferences(Constants.LOADER,data.user.employeeCode.toString())
                            else AtomOpsApp.savePreferences(Constants.LOADER,data.user.externalRefCode.toString())
                        }catch (e: Exception){}

                        if(binding.tvrem.isChecked){
                            AtomOpsApp.savePreferences(Constants.USERID,userId)
                            AtomOpsApp.savePreferences(Constants.EMP_PASS,password)
                            AtomOpsApp.savePreferences(Constants.REMEMBER,"Y")
                        }else{
                            AtomOpsApp.savePreferences(Constants.REMEMBER,"N")
                            AtomOpsApp.savePreferences(Constants.USERID,"")
                            AtomOpsApp.savePreferences(Constants.EMP_PASS,"")
                        }

                        AtomOpsApp.savePreferences(Constants.ID,data.user.id)
                        AtomOpsApp.savePreferences(Constants.EMP_CODE,data.user.username)
                        AtomOpsApp.savePreferences(Constants.EMP_CODE_N,data.user.employeeCode)
                        AtomOpsApp.savePreferences(Constants.EMP_ID,data.user.id)
                        AtomOpsApp.savePreferences(Constants.EMPNAME,data.user.firstName+" "+data.user.lastName)
                        AtomOpsApp.savePreferences(Constants.EMAIL,data.user.email)
                        AtomOpsApp.savePreferences(Constants.JWTTOKEN,data.accessToken)
                        AtomOpsApp.savePreferences(Constants.REFRESH,data.refreshToken)
                        AtomOpsApp.savePreferences(Constants.ISLOGIN,"true")

                        startActivity(Intent(this@LoginAct, Dashboard::class.java))
                        finish()   // Back from Dashboard should not return to Login
                    } else {
                        // 200 but status is not "success"
                        Utils.showDialog(this@LoginAct,"error",
                            body?.message?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: "Login failed",
                            R.drawable.ic_baseline_error_24)
                    }
                } else {
                    // 4xx/5xx: body() is null, the message is in errorBody()
                    Utils.showDialog(this@LoginAct,"error",
                        loginError(resp.errorBody()?.string(), resp.code()),
                        R.drawable.ic_baseline_error_24)
                }
            } catch (e: Exception) {
                DismissDialog()
                Utils.showDialog(this@LoginAct,"error", Utils.getErrorMessage(e),R.drawable.ic_baseline_error_24)
            }
        }
    }

    private fun validateCred() {
        Utils.showDialog(this@LoginAct,"error", "Please enter valid User id or Password",R.drawable.ic_baseline_error_24)
    }

    /** Reads {"code": "...", "message": "..."} from the error body. */
    private fun loginError(raw: String?, httpCode: Int): String {
        return try {
            val json = JSONObject(raw.orEmpty())
            json.optString("message", "")
                .ifBlank { json.optString("detail", "") }
                .ifBlank { Utils.getHttpErrorMessage(httpCode, "") }
        } catch (e: Exception) {
            Utils.getHttpErrorMessage(httpCode, "")
        }
    }

    private fun showError(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}