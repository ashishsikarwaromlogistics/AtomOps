package com.example.atomops.activities

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import com.example.atomops.AppProgressDialog
import com.example.atomops.AtomOpsApp
import com.example.atomops.Constants
import com.example.atomops.DocketAdapter
import com.example.atomops.R
import com.example.atomops.databinding.ActivityDocuementUnloadBinding
import com.example.atomops.databinding.ActivityDocumentScanBinding
import com.example.atomops.models.offlinedata.Docket
import com.example.atomops.models.scandoc.ScanDocMod
import com.example.atomops.models.scandoc.SubmitManifiest
import com.example.atomops.networking.ApiClient
import com.example.atomops.networking.ServiceInterface
import com.example.atomops.utils.Utils
import kotlinx.coroutines.launch
import org.json.JSONObject

class DocuementUnload : AppCompatActivity() {
    private lateinit var adapter: DocketAdapter
    private val api: ServiceInterface by lazy {
        ApiClient.getRetrofitclient().create(ServiceInterface::class.java)
    }
    // Source of truth; replace with API / Room data
    private val allDockets: MutableList<Docket> = mutableListOf()
    var tripid = ""
    var empid = ""
    var compcode = ""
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

    private lateinit var binding: ActivityDocuementUnloadBinding
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        //setContentView(R.layout.activity_docuement_unload)
        binding = DataBindingUtil.setContentView(this, R.layout.activity_docuement_unload)

        // Header gets the status-bar inset so the gradient draws behind it
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.header.setPadding(bars.left, bars.top, bars.right, 0)
            binding.main.setPadding(0, 0, 0, bars.bottom)
            insets
        }
        compcode = AtomOpsApp.getPreferences(Constants.COMP_CODE, "")
        empid = AtomOpsApp.getPreferences(Constants.EMP_ID, "")
        tripid = intent.getStringExtra("tripid").toString()

        // Create the adapter up front so refreshList() is always safe to call
        adapter = DocketAdapter()
        binding.rvDockets.adapter = adapter

        setupList()
        setupListeners()
        updateProgress()
    }

    /**
     * documentReceipt values shown in the list:
     *   PENDING      -> arrived / unloading, not received yet   (no tick)
     *   RECEIVED     -> scanned out of the pouch                 (tick)
     *   NOT_RECEIVED -> unloading closed without it, can still be received late (no tick)
     * Hidden: null (manifest not arrived yet) and NOT_RECORDED (old data, receipts not tracked)
     */
    private val visibleReceipts = setOf("PENDING", "RECEIVED", "NOT_RECEIVED")

    private fun setupList() {
        ShowDailog()
        lifecycleScope.launch {
            try {
                val res = api.getDocumentData(
                    "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""),
                    tripid,
                    AtomOpsApp.getPreferences(Constants.BCODE, "")      // branch, same as DocumentScan
                )
                if (res.isSuccessful) {
                    val unloading = res.body()?.data?.unloading
                    if (unloading != null) {
                        allDockets.clear()
                        for (manifest in unloading) {
                            for (d in manifest.dockets.orEmpty()) {
                                val receipt = d.documentReceipt?.uppercase() ?: continue   // null = not arrived yet
                                if (receipt !in visibleReceipts) continue                  // NOT_RECORDED
                                if (allDockets.any { it.docketNo == d.docketNo }) continue // no duplicates
                                allDockets.add(
                                    Docket(d.docketNo, receipt == "RECEIVED")             // RECEIVED -> tick
                                )
                            }
                        }
                        refreshList()
                        updateProgress()
                    } else {
                        Utils.showDialog(this@DocuementUnload, "error", "No data found", R.drawable.ic_baseline_error_24)
                    }
                } else {
                    try{
                        Utils.showDialog(this@DocuementUnload, "error", res.errorMessage(), R.drawable.ic_baseline_error_24)
                    }catch (e:Exception){
                        Utils.gettrycatcherror(this@DocuementUnload,e)
                    }
                }

            } catch (e: Exception) {
                Toast.makeText(this@DocuementUnload, e.localizedMessage ?: "Network error", Toast.LENGTH_SHORT).show()
            } finally {
                DismissDialog()
            }
        }
    }

    private fun setupListeners() {
        binding.ivBack.setOnClickListener { finish() }

        // Scan box: typing / scanning a docket number marks it as scanned
        binding.etscanSearch.doAfterTextChanged { text ->
            val input = text?.toString()?.trim().orEmpty()
            if (input.isEmpty()) return@doAfterTextChanged

            val index = allDockets.indexOfFirst { it.docketNo.equals(input, ignoreCase = true) }
            if (index == -1) return@doAfterTextChanged   // not a full match yet, keep waiting

            if (!allDockets[index].isScanned) {
                allDockets[index] = allDockets[index].copy(isScanned = true)
                refreshList()      // FIX: show the tick in the list
                updateProgress()   // FIX: progress bar, count and percent
                callAPiforScan(input)
                Toast.makeText(this, "$input scanned", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "$input already scanned", Toast.LENGTH_SHORT).show()
            }

            // FIX: clear the scan box (was clearing etSearch before)
            binding.etscanSearch.text?.clear()
        }

        // List search box: only filters the list
        binding.etSearch.doAfterTextChanged { refreshList() }

        binding.btnFilter.setOnClickListener {
            // TODO: show filter bottom sheet (All / Scanned / Pending)
        }
        binding.btnScan.setOnClickListener {
            // TODO: launch barcode scanner and call markScanned(result)
            Toast.makeText(this, "Open scanner", Toast.LENGTH_SHORT).show()
        }
        binding.btnSubmit.setOnClickListener {

            startActivity(
                Intent(this, TripsDetails::class.java).putExtra("currentstatus","GATE_IN").putExtra("tripid", intent.getStringExtra("tripid").toString())
            )
            /* Utils.showDialog2(this,"save ","are you sure to save this Document",R.drawable.ic_baseline_error_24,{
                 callSubmitApi()
             },{

             })*/
            //  callSubmitApi()
        }
    }

    private fun callSubmitApi() {
        val body = SubmitManifiest(
            actor = empid,
            companyCode = compcode.toInt()
        )
        lifecycleScope.launch {
            try {
                val resp = api.submitManifest(
                    "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""), tripid, body
                )
                ShowDailog()
                if (resp.code() == 200) {
                    DismissDialog()
                    Utils.showDialog(this@DocuementUnload,"Success",resp.body()!!.message.toString(),R.drawable.green_check,{
                        finish()
                        startActivity(Intent(this@DocuementUnload, LoadingUnloading::class.java))
                    })
                } else {
                    DismissDialog()
                    Utils.geterrormessagewithcode(this@DocuementUnload, resp.code(), resp.message())
                }
            } catch (e: Exception) {
                DismissDialog()
                Utils.gettrycatcherror(this@DocuementUnload, e)
            }
        }
    }

    private fun callAPiforScan(docketNo: String) {
        val mod = ScanDocMod(AtomOpsApp.getPreferences(Constants.BCODE,""),empid, compcode.toInt(), docketNo)   // use ReceiveDocMod(docketNo, BCODE) after the ServiceInterface fix
        lifecycleScope.launch {
            try {
                val response = api.documentreceive("Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""), tripid, mod)
                if (response.isSuccessful) {
                    // RECEIVED or ALREADY_RECEIVED: both mean the document is received -> tick
                    markReceived(docketNo)
                    Toast.makeText(this@DocuementUnload, "$docketNo received", Toast.LENGTH_SHORT).show()
                } else {
                    revertScan(docketNo)
                    val (code, detail) = readError(response.errorBody()?.string(), response.code())
                    Utils.showDialog(this@DocuementUnload, "Error", friendlyMessage(code, detail), R.drawable.ic_baseline_error_24)
                    setupList()            // a refusal can change several dockets: reload from server
                }
            } catch (e: Exception) {
                revertScan(docketNo)
                Utils.gettrycatcherror(this@DocuementUnload, e)
            }
        }
    }
    /** Server accepted the receipt: show the tick and update progress. */
    private fun markReceived(docketNo: String) {
        val index = allDockets.indexOfFirst { it.docketNo.equals(docketNo, true) }
        if (index == -1) return
        allDockets[index] = allDockets[index].copy(isScanned = true)
        refreshList()
        updateProgress()
    }

    /** Reads {"errorCode": "...", "detail": "..."} from the error body. */
    private fun readError(raw: String?, httpCode: Int): Pair<String, String> {
        return try {
            val json = JSONObject(raw.orEmpty())
            val code = json.optString("errorCode", "")
            val detail = json.optString("detail", "")
                .ifBlank { json.optString("message", "") }
                .ifBlank { json.optString("title", "") }
                .ifBlank { "Something went wrong ($httpCode)" }
            code to detail
        } catch (e: Exception) {
            "" to "Something went wrong ($httpCode)"
        }
    }

    /** Clear text for known codes; otherwise the server's detail. */
    private fun friendlyMessage(code: String, detail: String): String = when (code) {
        "TRIP_NOT_GATED_IN_HERE"         -> "Vehicle has not gated in at your branch yet."
        "DOCKET_NOT_ON_TRIP"             -> "This docket is not on this trip."
        "DOCUMENT_NOT_FOR_THIS_BRANCH"   -> "This document is for a later stop. Put it back in the pouch."
        "DOCUMENT_PAST_ITS_STOP"         -> "This document's stop has already passed."
        "DOCUMENT_RECEIPT_WINDOW_CLOSED" -> "Receipt window is closed for this document."
        else -> detail
    }

    /** Undo a local scan if the API call failed, so progress matches the server. */
    private fun revertScan(docketNo: String) {
        val index = allDockets.indexOfFirst { it.docketNo.equals(docketNo, true) }
        if (index == -1) return
        allDockets[index] = allDockets[index].copy(isScanned = false)
        refreshList()
        updateProgress()
    }

    private fun markScanned(docketNo: String) {
        val index = allDockets.indexOfFirst { it.docketNo.equals(docketNo, true) }
        if (index == -1) {
            Toast.makeText(this, "Docket not found", Toast.LENGTH_SHORT).show()
            return
        }
        if (allDockets[index].isScanned) {
            Toast.makeText(this, "$docketNo already scanned", Toast.LENGTH_SHORT).show()
            return
        }
        allDockets[index] = allDockets[index].copy(isScanned = true)
        refreshList()
        updateProgress()
        callAPiforScan(docketNo)
    }

    private fun refreshList() {
        if (!::adapter.isInitialized) return
        val query = binding.etSearch.text?.toString()?.trim().orEmpty()
        val filtered = if (query.isEmpty()) allDockets
        else allDockets.filter { it.docketNo.contains(query, ignoreCase = true) }
        adapter.submitList(filtered.toList())
    }

    private fun updateProgress() {
        val total = allDockets.size
        val done = allDockets.count { it.isScanned }
        val percent = if (total == 0) 0 else Math.round(done * 100f / total)
        binding.tvCount.text = String.format("%02d/%02d", done, total)
        binding.tvPercent.text = "$percent%"
        binding.progressBar.progress = percent
    }
}