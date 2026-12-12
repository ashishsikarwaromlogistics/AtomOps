package com.example.atomops.activities

import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import com.example.atomops.AppProgressDialog
import com.example.atomops.AtomOpsApp
import com.example.atomops.Constants
import com.example.atomops.R
import com.example.atomops.adapters.OffloadBoxRow
import com.example.atomops.adapters.OffloadBoxState
import com.example.atomops.adapters.OffloadDocketAdapter
import com.example.atomops.adapters.OffloadDocketRow
import com.example.atomops.database.daos.OffLoadBoxDao
import com.example.atomops.database.tables.OffLoadBox
import com.example.atomops.databinding.ActivityOffLoadBinding
import com.example.atomops.models.bulkids.BulkIdGenMod
import com.example.atomops.models.bulkids.Item
import com.example.atomops.models.findbox.FIndBoxMod
import com.example.atomops.models.offload.OffloadBulkReq
import com.example.atomops.models.offload.OffloadData
import com.example.atomops.models.offload.OffloadItem
import com.example.atomops.networking.ApiClient
import com.example.atomops.networking.ServiceInterface
import com.example.atomops.utils.Utils
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

/**
 * Offload: take the removed CNs' boxes off the truck back into hub inventory.
 * Every box and scan is kept in the OffLoadBox table, so scans survive leaving the screen.
 *
 * Intent extras: "tripid" (required), "vehicleNo" (optional, for the subtitle).
 *
 * O1  GET  /trips/{tripNo}/offload?branch=           -> CNs + boxes to take off, scan values
 * D   POST /dockets/boxes/query                      -> scanAction per box
 * E   POST /scans/bulk          (Generateevenidbulk) -> scan id per scanned box
 * O2  POST /trips/{tripNo}/offload/boxes/bulk (completeUnloading) -> boxes off
 */
class OffLoadAct : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var binding: ActivityOffLoadBinding
    private lateinit var adapter: OffloadDocketAdapter
    private lateinit var textToSpeech: TextToSpeech
    private lateinit var offloadDao: OffLoadBoxDao
    private val api: ServiceInterface by lazy {
        ApiClient.getRetrofitclient().create(ServiceInterface::class.java)
    }

    private var tripId = ""
    private var serial = ""
    private var branch = ""

    // scan values from O1 (unloading values until O1 answers)
    private var eventType = "IN_SCAN"
    private var scanStage = "UNLOAD"
    private var scanBranch = ""

    // docket order + labels from O1: docketNo -> (manifestNo, customer)
    private val docketInfo = LinkedHashMap<String, Pair<String, String>>()
    private var busy = false

    private val appprogress: AppProgressDialog by lazy { AppProgressDialog(this) }
    private fun ShowDailog() { if (!isFinishing && !appprogress.isShowing) appprogress.show() }
    private fun DismissDialog() { if (appprogress.isShowing) appprogress.dismiss() }
    var currentManifest=""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = DataBindingUtil.setContentView(this, R.layout.activity_off_load)

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.header.setPadding(
                binding.header.paddingLeft, bars.top + binding.header.paddingBottom,
                binding.header.paddingRight, binding.header.paddingBottom
            )
            binding.main.setPadding(0, 0, 0, maxOf(bars.bottom, ime.bottom))
            insets
        }

        textToSpeech = TextToSpeech(this, this)
        offloadDao = (application as AtomOpsApp).database.offLoadBoxDao()
        tripId = intent.getStringExtra("tripid").orEmpty()
        serial = Utils.getSerial(this)
        branch = AtomOpsApp.getPreferences(Constants.BCODE, "")
        scanBranch = branch

        binding.tvTripNo.text = tripId
        setSubtitle(intent.getStringExtra("vehicleNo").orEmpty())

        adapter = OffloadDocketAdapter()
        binding.rvDockets.adapter = adapter

        setupListeners()
        lifecycleScope.launch { refreshList() }    // saved scans show at once, also offline
    }

    override fun onResume() {
        super.onResume()
        loadOffload()                              // O1 every time the screen opens
    }

    private fun setupListeners() {
        binding.ivClose.setOnClickListener { finish() }
        binding.btnClose.setOnClickListener { finish() }   // scans are saved in OffLoadBox

        binding.etBoxBarcode.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_UNSPECIFIED) {
                submitTyped(); true
            } else false
        }
        binding.btnScan.setOnClickListener { submitTyped() }
        binding.btnComplete.setOnClickListener { Generateevenidbulk() }
        binding.swipeRefresh.setOnRefreshListener { loadOffload() }
    }

    private fun submitTyped() {
        val value = binding.etBoxBarcode.text?.toString()?.trim().orEmpty()
        binding.etBoxBarcode.setText("")
        binding.etBoxBarcode.requestFocus()
        if (value.isNotEmpty()) validateBox(value)
    }

    // ------------------------------------------------------------------
    // O1: the CNs to take off -> OffLoadBox table
    // ------------------------------------------------------------------
    private fun loadOffload() {
        if (busy) { binding.swipeRefresh.isRefreshing = false; return }
        if (!Utils.haveInternet(this)) {
            binding.swipeRefresh.isRefreshing = false
            return                                  // screen keeps showing the saved table
        }
        busy = true
        if (!binding.swipeRefresh.isRefreshing) ShowDailog()
        lifecycleScope.launch {
            try {
                val resp = api.getOffload(bearer(), tripId, branch)
                if (!resp.isSuccessful) {
                    val (code, detail) = readApiError(resp.errorBody()?.string(), resp.code())
                    showError(offloadMessage(code, detail))
                    return@launch
                }
                val data = resp.body()?.data
                if (data == null) { showEmpty("No offload data found"); return@launch }

                saveOffload(data)
                if (data.status == "COMPLETED") {
                    offloadDao.deleteByTrip(tripId)
                    refreshList()
                    Utils.showDialog(
                        this@OffLoadAct, "Offload complete",
                        "All removed CNs are off the truck.", R.drawable.green_check, { goToTripList() }
                    )
                    return@launch
                }
                queryBoxes()                        // scanAction per box
                refreshList()
            } catch (e: Exception) {
                Utils.gettrycatcherror(this@OffLoadAct, e)
            } finally {
                busy = false
                DismissDialog()
                binding.swipeRefresh.isRefreshing = false
            }
        }
    }

    /** Inserts new boxes (scans of existing ones are kept), updates server state, removes dropped boxes. */
    private suspend fun saveOffload(data: OffloadData) {
        data.scan?.let { s ->
            s.eventType?.takeIf { it.isNotBlank() }?.let { eventType = it }
            s.scanStage?.takeIf { it.isNotBlank() }?.let { scanStage = it }
            s.branchCode?.takeIf { it.isNotBlank() }?.let { scanBranch = it }
        }
        data.vehicleNo?.takeIf { it.isNotBlank() }?.let { setSubtitle(it) }

        docketInfo.clear()
        val serverBoxes = HashSet<String>()
        for (d in data.dockets.orEmpty()) {
            val docketNo = d.docketNo ?: continue
            docketInfo[docketNo] = d.manifestNo.orEmpty() to d.customerName.orEmpty()
            for (b in d.boxes.orEmpty()) {
                val code = b.boxCode ?: continue
                serverBoxes += code
                offloadDao.insertIfNew(
                    OffLoadBox(
                        tripId = tripId,
                        docketNo = docketNo,
                        manifestNo = d.manifestNo.orEmpty(),
                        boxCode = code,
                        clientRef = Utils.GenrateUUID(),       // only used when the row is new
                        offloaded = b.offloaded == true
                    )
                )
                offloadDao.updateFromServer(tripId, code, docketNo, d.manifestNo.orEmpty(), b.offloaded == true)
            }
        }
        // a CN the planner put back on the trip is no longer to take off
        for (row in offloadDao.getByTrip(tripId)) {
            if (row.boxCode !in serverBoxes) offloadDao.deleteBox(tripId, row.boxCode)
        }
    }

    // ------------------------------------------------------------------
    // D: boxes query with the O1 scan values
    // ------------------------------------------------------------------
    private suspend fun queryBoxes() {
        val docketNos = docketInfo.keys.toList()
        if (docketNos.isEmpty()) return
        val mod = FIndBoxMod(
            AtomOpsApp.getPreferences(Constants.COMP_CODE, "").toIntOrNull() ?: 0,
            docketNos, eventType, scanStage, scanBranch
        )
        val resp = api.getAllboxes(bearer(), mod)
        if (!resp.isSuccessful) {
            val (code, detail) = readApiError(resp.errorBody()?.string(), resp.code())
            showError(offloadMessage(code, detail))
            return
        }
        for (d in resp.body()?.data?.dockets.orEmpty()) {
            for (b in d.boxes) {
                val row = offloadDao.getBox(tripId, b.boxCode) ?: continue   // only CNs to take off
                if (row.offloaded) continue
                when (b.scanAction) {
                    // scanned earlier (this phone or another), not yet sent to mm: tick + reuse its id
                    "ALREADY_SCANNED" -> offloadDao.markAlreadyScanned(
                        tripId, row.boxCode, b.lastMovement?.scanEventId.orEmpty()
                    )
                    "NOT_HERE" -> offloadDao.updateScanAction(tripId, row.boxCode, "NOT_HERE", "At another branch")
                    "NOT_SCANNABLE" -> offloadDao.updateScanAction(
                        tripId, row.boxCode, "NOT_SCANNABLE", if (b.voided) "Box voided" else "Can't be scanned"
                    )
                    else -> offloadDao.updateScanAction(tripId, row.boxCode, "SCAN", "")
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Operator scans a box (saved in OffLoadBox)
    // ------------------------------------------------------------------
    private fun validateBox(raw: String) {
        lifecycleScope.launch {
            val row = offloadDao.getBox(tripId, raw)
                ?: offloadDao.getBox(tripId, Utils.revertTransform(raw))
            when {
                row == null -> {
                    speak("Keep on truck")
                    showError("$raw is not one of the CNs to take off.\nKeep this box on the truck.")
                }
                row.offloaded -> { speak("Already off"); showLine("${row.boxCode} is already off the truck") }
                row.scanAction == "NOT_HERE" || row.scanAction == "NOT_SCANNABLE" -> {
                    speak("Cannot scan"); showError("${row.boxCode}: ${row.note}")
                }
                row.isScan -> { speak("Duplicate Barcode"); showLine("${row.boxCode} already scanned") }
                else -> {
                    offloadDao.markScanned(tripId, row.boxCode, Utils.getCurrentTimestamp())
                    speak("Scan")
                    showLine("✓ ${row.boxCode} scanned")
                }
            }
            refreshList()
        }
    }

    // ------------------------------------------------------------------
    // btnComplete -> E: scan ids for scanned boxes that have none yet
    // ------------------------------------------------------------------
    private fun Generateevenidbulk() {
        if (!Utils.haveInternet(this)) return
        if (busy) return
        lifecycleScope.launch {
            try {
                val rows = offloadDao.getNeedEventId(tripId)

                // nothing to generate -> go straight to offload
                if (rows.isEmpty()) {
                    completeUnloading()
                    return@launch
                }

                busy = true
                ShowDailog()
                var errors = ""
                for (chunk in rows.chunked(500)) {            // max 500 per call
                    val items: MutableList<Item> = mutableListOf()
                    for (i in chunk) {
                        items.add(
                            Item(
                                boxCode = i.boxCode,
                                branchCode = scanBranch,
                                clientRef = i.clientRef,
                                companyCode = AtomOpsApp.getPreferences(Constants.COMP_CODE, ""),
                                deviceId = serial,
                                eventType = eventType,                 // from O1 "scan"
                                expectedDocketNo = i.docketNo,
                                locationCode = "",
                                scanStage = scanStage,                 // from O1 "scan"
                                scannedAt = i.scannedAt.ifBlank { Utils.getCurrentTimestamp() },
                                scannedBy = AtomOpsApp.getPreferences(Constants.EMP_ID, ""),
                                        workRef = currentManifest
                            )
                        )
                    }
                    val mod = BulkIdGenMod(
                        companyCode = AtomOpsApp.getPreferences(Constants.COMP_CODE, "").toIntOrNull() ?: 0,
                        items = items
                    )
                    val resp = api.bulkScan(bearer(), mod)

                    if (resp.isSuccessful) {
                        if (resp.body()?.status == "SUCCESS") {
                            for (r in resp.body()?.data?.results.orEmpty()) {
                                if (r.outcome == "APPLIED" || r.outcome == "APPLIED_IDEMPOTENT") {
                                    offloadDao.updateEventId(tripId, r.boxCode, r.publicEventId?.toString().orEmpty())
                                } else {
                                    offloadDao.updateNote(tripId, r.boxCode, r.outcome.orEmpty())
                                    errors += r.boxCode + " " + r.outcome + " " + (r.boxStatus ?: "") + "\n"
                                }
                            }
                        } else {
                            errors += bodyMessage(resp.body()?.message) + "\n"
                        }
                    } else {
                        val (code, detail) = readApiError(resp.errorBody()?.string(), resp.code())
                        errors += offloadMessage(code, detail) + "\n"
                    }
                }

                busy = false
                DismissDialog()
                refreshList()
                if (errors.isNotEmpty()) {
                    speak("Some boxes failed")
                    showError(errors.trim())
                } else {
                    completeUnloading()
                }
            } catch (e: Exception) {
                busy = false
                DismissDialog()
                Utils.gettrycatcherror(this@OffLoadAct, e)
            }
        }
    }

    // ------------------------------------------------------------------
    // O2: boxes off, with the scan ids from Generateevenidbulk()
    // ------------------------------------------------------------------
    private fun completeUnloading() {
        if (!Utils.haveInternet(this)) return
        lifecycleScope.launch {
            val rows = offloadDao.getReadyToOffload(tripId)
            if (rows.isEmpty()) {
                showError("Scan the boxes first")
                return@launch
            }
            busy = true
            ShowDailog()
            val errors = mutableListOf<String>()
            var completed = false
            try {
                for (chunk in rows.chunked(500)) {            // max 500 per call
                    val body = OffloadBulkReq(
                        branch = branch,
                        items = chunk.map { OffloadItem(it.docketNo, it.boxCode, it.eventid) }
                    )
                    val resp = api.offloadBoxesBulk(bearer(), tripId, body)
                    if (!resp.isSuccessful) {
                        val (code, detail) = readApiError(resp.errorBody()?.string(), resp.code())
                        errors += offloadMessage(code, detail)
                        if (code == "DOCK_NOT_HELD") break     // nothing passes until a dock is held
                        continue
                    }
                    val data = resp.body()?.data
                    for (r in data?.results.orEmpty()) {
                        val box = r.boxCode ?: continue
                        when (r.outcome) {
                            "OFFLOADED", "ALREADY_OFFLOADED" -> offloadDao.markOffloaded(tripId, box)
                            "ERROR" -> errors += "$box: server error, press Complete again"
                            else -> {                               // REJECTED
                                val why = itemMessage(r.errorCode.orEmpty(), r.message.orEmpty())
                                when (r.errorCode) {
                                    // bad / wrong scan id: the box must be scanned again
                                    "SCAN_REQUIRED", "SCAN_INVALID", "SCAN_NOT_AN_OFFLOAD",
                                    "BOX_NOT_BEING_OFFLOADED" -> offloadDao.clearScan(tripId, box, why)
                                    else -> offloadDao.updateNote(tripId, box, why)
                                }
                                errors += "$box: $why"
                            }
                        }
                    }
                    if (data?.completed == true) completed = true
                }
            } catch (e: Exception) {
                busy = false
                DismissDialog()
                Utils.gettrycatcherror(this@OffLoadAct, e)       // scans stay saved; press Complete again
                refreshList()
                return@launch
            }
            busy = false
            DismissDialog()

            when {
                completed -> {
                    offloadDao.deleteByTrip(tripId)               // offload finished: local rows not needed
                    refreshList()
                    speak("Offload complete")
                    Utils.showDialog(
                        this@OffLoadAct, "Offload complete",
                        "All removed CNs are off the truck. The truck can be sealed now.",
                        R.drawable.green_check, { goToTripList() }
                    )
                }
                errors.isNotEmpty() -> {
                    refreshList()
                    speak("Some boxes failed")
                    showError(groupErrors(errors))
                    loadOffload()
                }
                else -> {
                    speak("Saved")
                    showLine("Boxes saved")
                    loadOffload()                                 // server counts are the truth
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // UI (always drawn from the OffLoadBox table)
    // ------------------------------------------------------------------
    private suspend fun refreshList() {
        val all = offloadDao.getByTrip(tripId)
        val byDocket = all.groupBy { it.docketNo }

        // O1 order when known, otherwise the table's order (offline)
        val order = if (docketInfo.isNotEmpty()) docketInfo.keys.toList() else byDocket.keys.toList()
        val rows = order.map { docketNo ->
            currentManifest=byDocket[docketNo]?.firstOrNull()?.manifestNo.orEmpty()
            val info = docketInfo[docketNo]
            val list = byDocket[docketNo].orEmpty().map { b ->
                val state = when {
                    b.offloaded -> OffloadBoxState.OFF
                    b.isScan -> OffloadBoxState.SCANNED
                    b.scanAction == "NOT_HERE" || b.scanAction == "NOT_SCANNABLE" -> OffloadBoxState.BLOCKED
                    else -> OffloadBoxState.PENDING
                }
                OffloadBoxRow(b.boxCode, state, b.note)
            }
            OffloadDocketRow(
                docketNo,
                info?.first ?: byDocket[docketNo]?.firstOrNull()?.manifestNo.orEmpty(),
                info?.second.orEmpty(),
                list
            )
        }
        adapter.submitList(rows)

        val total = all.size
        val scanned = all.count { it.offloaded || it.isScan }
        val pending = total - scanned
        val docketCount = rows.size
        binding.tvExpected.text = total.toString()
        binding.tvExpectedSub.text = "$docketCount docket${if (docketCount == 1) "" else "s"}"
        binding.tvScanned.text = scanned.toString()
        binding.tvPending.text = pending.toString()
        binding.tvDocketCount.text = "$docketCount docket${if (docketCount == 1) "" else "s"}"
        binding.progressOverall.setProgressCompat(if (total == 0) 0 else scanned * 100 / total, true)
        if (rows.isEmpty()) showEmpty(if (Utils.haveInternet(this)) "Loading…" else "No internet. Pull down to retry.")
        else binding.tvEmpty.visibility = View.GONE

        val toSend = all.count { !it.offloaded && it.isScan }
        val enabled = toSend > 0
        binding.btnComplete.isEnabled = enabled
        binding.btnComplete.setBackgroundResource(
            if (enabled) R.drawable.bg_vs_btn_enabled else R.drawable.bg_vs_btn_disabled
        )
        binding.btnComplete.text = if (!enabled || pending == 0) "Complete Unloading" else "Send $toSend scanned"
    }

    private fun setSubtitle(vehicleNo: String) {
        binding.tvSubtitle.text = if (vehicleNo.isBlank())
            "Revised gate-out · unload the removed CNs' boxes back into hub inventory"
        else
            "Revised gate-out · unload the removed CNs' boxes from $vehicleNo back into hub inventory"
    }

    private fun showEmpty(msg: String) {
        binding.tvEmpty.text = msg
        binding.tvEmpty.visibility = View.VISIBLE
    }

    private fun showLine(msg: String) { binding.tvLastScan.text = msg }

    private fun showError(msg: String) {
        Utils.showDialog(this, "error", msg, R.drawable.ic_baseline_error_24)
    }

    private fun goToTripList() {
        startActivity(
            Intent(this, LoadingUnloading::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------
    private fun bearer() = "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, "")

    private fun bodyMessage(msg: Any?): String =
        msg?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: "Something went wrong"

    /** Same reason for many boxes -> one line with the box count. */
    private fun groupErrors(errors: List<String>): String =
        errors.groupBy { it.substringAfter(": ", it) }
            .map { (reason, list) -> if (list.size > 1) "$reason (${list.size} boxes)" else list.first() }
            .joinToString("\n")

    private fun readApiError(raw: String?, httpCode: Int): Pair<String, String> {
        return try {
            val json = JSONObject(raw.orEmpty())
            val code = json.optString("errorCode", "")
            val detail = json.optString("detail", "")
                .ifBlank { json.optString("message", "") }
                .ifBlank { "Something went wrong ($httpCode)" }
            code to detail
        } catch (e: Exception) {
            "" to "Something went wrong ($httpCode)"
        }
    }

    private fun offloadMessage(code: String, detail: String): String = when (code) {
        "DOCK_NOT_HELD" -> "Waiting for a dock. Try again when the truck is on a dock."
        "BATCH_TOO_LARGE" -> "Too many boxes in one call."
        else -> detail
    }

    private fun itemMessage(code: String, message: String): String = when (code) {
        "BOX_NOT_BEING_OFFLOADED" -> "Keep this box on the truck"
        "SCAN_REQUIRED", "SCAN_INVALID" -> "Bad scan id, scan the box again"
        "SCAN_NOT_AN_OFFLOAD" -> "Scan the box again"
        "BOX_CODE_REQUIRED" -> "Box code missing"
        else -> message.ifBlank { code.ifBlank { "Rejected" } }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) textToSpeech.language = Locale.US
    }

    private fun speak(text: String) {
        try { textToSpeech.speak(text.lowercase(Locale.US), TextToSpeech.QUEUE_FLUSH, null, null) }
        catch (e: Exception) { }
    }

    override fun onDestroy() {
        DismissDialog()
        textToSpeech.stop()
        textToSpeech.shutdown()
        super.onDestroy()
    }
}
