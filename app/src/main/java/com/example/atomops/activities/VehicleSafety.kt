package com.example.atomops.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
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
import com.example.atomops.adapters.SafetyKitAdapter
import com.example.atomops.adapters.SafetyKitRow
import com.example.atomops.databinding.ActivityVehicleSafetyBinding
import com.example.atomops.models.safetykit.SafetyKit
import com.example.atomops.models.safetykit.SafetyKitFinishReq
import com.example.atomops.models.safetykit.SafetyKitScan
import com.example.atomops.networking.ApiClient
import com.example.atomops.networking.ServiceInterface
import com.example.atomops.utils.Utils
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

/**
 * Vehicle safety kit checklist (API M1 / M2).
 *
 * Intent extras:
 *  - "tripid"       (required)
 *  - "vehicleNo"    (optional, shown until M1 answers)
 *  - "source", "destination" (optional, shown in the trip card)
 *
 * Flow: open -> getSafetyKitData() -> operator scans serials (kept as a draft that survives
 * an app restart) -> SaveSafetyKit() sends every scan in one batch.
 */
class VehicleSafety : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var binding: ActivityVehicleSafetyBinding
    private lateinit var adapter: SafetyKitAdapter
    private lateinit var textToSpeech: TextToSpeech
    private val gson = Gson()

    private var tripId = ""
    private var source = ""
    private var destination = ""

    private var safetyKit: SafetyKit? = null                                  // checklist from M1
    private val safetyKitScans: MutableList<SafetyKitScan> = mutableListOf()  // operator's scans (draft)

    private val appprogress: AppProgressDialog by lazy { AppProgressDialog(this) }
    private fun ShowDailog() { if (!isFinishing && !appprogress.isShowing) appprogress.show() }
    private fun DismissDialog() { if (appprogress.isShowing) appprogress.dismiss() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = DataBindingUtil.setContentView(this, R.layout.activity_vehicle_safety)

        // Gradient header draws behind the status bar; bottom bar stays above the nav bar
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.header.setPadding(
                binding.header.paddingLeft, bars.top, binding.header.paddingRight, 0
            )
            binding.main.setPadding(0, 0, 0, maxOf(bars.bottom, ime.bottom))
            insets
        }

        textToSpeech = TextToSpeech(this, this)

        tripId = intent.getStringExtra("tripid").orEmpty()
        source = intent.getStringExtra("source").orEmpty()
        destination = intent.getStringExtra("destination").orEmpty()
        binding.tvTripNo.text = tripId
        showTripSub(intent.getStringExtra("vehicleNo").orEmpty())

        adapter = SafetyKitAdapter()
        binding.rvKitItems.adapter = adapter

        setupListeners()
        render()
        getSafetyKitData()
    }

    private fun setupListeners() {
        binding.ivBack.setOnClickListener { finish() }

        // Hardware scanners send Enter/Done after the barcode
        binding.etKitBarcode.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_UNSPECIFIED) {
                submitTypedBarcode()
                true
            } else false
        }
        binding.btnAdd.setOnClickListener { submitTypedBarcode() }

        // TODO: hook a camera barcode scanner here; for now it focuses the input for the scanner/keyboard
        binding.btnCamera.setOnClickListener {
            binding.etKitBarcode.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(binding.etKitBarcode, InputMethodManager.SHOW_IMPLICIT)
        }

        binding.btnSave.setOnClickListener { onSaveClicked() }
    }

    private fun submitTypedBarcode() {
        val value = binding.etKitBarcode.text?.toString()?.trim().orEmpty()
        binding.etKitBarcode.setText("")
        binding.etKitBarcode.requestFocus()
        if (value.isNotEmpty()) addSafetyKitScan(value)
    }

    // ------------------------------------------------------------------
    // M1: GET /trips/{tripNo}/safety-kit?branch=   (first call opens the stage)
    // ------------------------------------------------------------------
    private fun getSafetyKitData() {
        if (!Utils.haveInternet(this)) {
            showEmpty("Connect to load the safety kit")
            return
        }
        showEmpty("Loading safety kit…")
        ShowDailog()
        lifecycleScope.launch {
            try {
                val resp = ApiClient.getRetrofitclient()
                    .create(ServiceInterface::class.java)
                    .getSafetyKit(
                        "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""),
                        tripId,
                        AtomOpsApp.getPreferences(Constants.BCODE, "")
                    )
                DismissDialog()

                if (resp.isSuccessful) {
                    val kit = resp.body()?.data
                    if (kit == null) {
                        showEmpty("No safety kit data received")
                        return@launch
                    }
                    safetyKit = kit
                    showTripSub(kit.vehicleNo.orEmpty())
                    showStage(kit.stage)

                    when (kit.status) {
                        "NOT_REQUIRED" -> {
                            render()
                            Utils.showDialog(
                                this@VehicleSafety, "Safety Kit",
                                "No safety kit needed for this vehicle.",
                                R.drawable.green_check, { goToTripList() }
                            )
                        }
                        "COMPLETE", "SHORT" -> {
                            clearDraft()
                            render()
                            Utils.showDialog(
                                this@VehicleSafety, "Safety Kit",
                                "Safety kit already finished (${kit.status}).",
                                R.drawable.green_check, { goToTripList() }
                            )
                        }
                        else -> {                       // PENDING: restore any saved scans, then scan
                            loadDraft()
                            render()
                        }
                    }
                } else {
                    val (code, detail) = readApiError(resp.errorBody()?.string(), resp.code())
                    if (code == "SAFETY_KIT_CHECK_OFF") {
                        Utils.showDialog(this@VehicleSafety, "Safety Kit", safetyKitMessage(code, detail),
                            R.drawable.ic_baseline_error_24, { finish() })
                    } else {
                        showEmpty(safetyKitMessage(code, detail))
                        showError(safetyKitMessage(code, detail))
                    }
                }
            } catch (e: Exception) {
                DismissDialog()
                showEmpty("Could not load the safety kit")
                Utils.gettrycatcherror(this@VehicleSafety, e)
            }
        }
    }

    // ------------------------------------------------------------------
    // Scanning (offline, checked against the loaded checklist)
    // ------------------------------------------------------------------
    private fun addSafetyKitScan(rawSerial: String) {
        val kit = safetyKit ?: run { showError("Connect to load the safety kit"); return }
        if (kit.finished == true) { showError("Safety kit is already finished"); return }

        val serial = normalize(rawSerial)

        // item types this serial belongs to
        val types = kit.items.orEmpty().filter { item ->
            item.serials.orEmpty().any { normalize(it.serialNo.orEmpty()) == serial }
        }.mapNotNull { it.deviceType }

        when {
            types.isEmpty() -> {
                speak("Not this vehicle")
                showError("$serial is not this vehicle's kit item")
            }
            safetyKitScans.any { normalize(it.serialNo) == serial } -> {
                speak("Already scanned")
                showError("$serial already scanned")
            }
            types.size > 1 -> askDeviceType(serial, types)       // same serial on two item types
            else -> {
                safetyKitScans.add(SafetyKitScan(serial, null))
                speak("Scan")
                saveDraft()
                render()
            }
        }
    }

    /** Serial is listed under more than one item type: operator chooses which. */
    private fun askDeviceType(serial: String, types: List<String>) {
        val labels = types.map { t ->
            safetyKit?.items.orEmpty().firstOrNull { it.deviceType == t }?.label ?: t
        }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Which item is $serial?")
            .setItems(labels) { _, which ->
                safetyKitScans.add(SafetyKitScan(serial, types[which]))
                speak("Scan")
                saveDraft()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------
    // M2: POST /trips/{tripNo}/safety-kit/finish   (whole batch at once)
    // ------------------------------------------------------------------
    private fun onSaveClicked() {
        val kit = safetyKit ?: run { showError("Connect to load the safety kit"); return }
        if (kit.finished == true) { goToTripList(); return }

        val remaining = totalExpected() - totalScanned()
        if (remaining > 0) {
            // Quantity never blocks: unscanned items are recorded MISSING
            Utils.showDialog2(
                this, "Items not scanned",
                "$remaining item(s) are not scanned and will be recorded MISSING.\nFinish anyway?",
                R.drawable.ic_baseline_error_24,
                { SaveSafetyKit() }, {}
            )
        } else {
            SaveSafetyKit()
        }
    }

    private fun SaveSafetyKit() {
        val kit = safetyKit
        val checkId = kit?.checkId
        if (kit == null || checkId == null) {
            showError("Connect to load the safety kit")
            return
        }
        if (!Utils.haveInternet(this)) {
            showError("Pending sync: scans are saved on this phone. Connect and press Save again.")
            return
        }

        val body = SafetyKitFinishReq(
            checkId = checkId,
            branch  = AtomOpsApp.getPreferences(Constants.BCODE, ""),
            stage   = kit.stage.orEmpty(),
            scans   = safetyKitScans.toList()          // [] is allowed: finishes SHORT
        )

        ShowDailog()
        lifecycleScope.launch {
            try {
                val resp = ApiClient.getRetrofitclient()
                    .create(ServiceInterface::class.java)
                    .finishSafetyKit(
                        "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""),
                        tripId,
                        body
                    )
                DismissDialog()

                if (resp.isSuccessful) {
                    // ATOM acknowledged (also when alreadyFinished = true): drop the draft
                    clearDraft()
                    val finished = resp.body()?.data?.kit
                    if (finished != null) safetyKit = finished
                    render()
                    val missing = finished?.items.orEmpty().sumOf { it.missing ?: 0 }
                    speak("Safety kit saved")
                    Utils.showDialog(
                        this@VehicleSafety, "Safety Kit",
                        "Safety kit saved (${finished?.status ?: "DONE"})" +
                                if (missing > 0) "\n$missing item(s) recorded MISSING" else "",
                        R.drawable.green_check, { goToTripList() }
                    )
                } else {
                    val raw = resp.errorBody()?.string()
                    val (code, detail) = readApiError(raw, resp.code())
                    when (code) {
                        // nothing saved: fix the draft, operator presses Save again
                        "SAFETY_KIT_SCANS_REJECTED" -> {
                            val msg = fixRejectedScans(raw)
                            saveDraft()
                            render()
                            showError(msg)
                        }
                        // draft no longer valid: drop it and reload the checklist
                        "SAFETY_KIT_STAGE_FINISHED", "SAFETY_KIT_CHECK_SUPERSEDED",
                        "SAFETY_KIT_STAGE_MISMATCH", "NOT_FOUND" -> {
                            clearDraft()
                            showError(safetyKitMessage(code, detail))
                            getSafetyKitData()
                        }
                        "SAFETY_KIT_NOT_DUE" -> Utils.showDialog(
                            this@VehicleSafety, "Safety Kit", safetyKitMessage(code, detail),
                            R.drawable.ic_baseline_error_24, { goToTripList() }
                        )
                        else -> showError(safetyKitMessage(code, detail))
                    }
                }
            } catch (e: Exception) {
                DismissDialog()
                Utils.gettrycatcherror(this@VehicleSafety, e)   // draft kept; same body is sent on retry
            }
        }
    }

    /** 422 SAFETY_KIT_SCANS_REJECTED: drop unusable scans, return a message listing them. */
    private fun fixRejectedScans(raw: String?): String {
        return try {
            val arr = JSONObject(raw.orEmpty()).optJSONArray("rejectedScans")
                ?: return "Some scans were rejected. Nothing was saved."
            val lines = mutableListOf<String>()
            val toRemove = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val serial = normalize(r.optString("serialNo"))
                when (r.optString("reason")) {
                    "SAFETY_KIT_SERIAL_NOT_ON_VEHICLE" -> { toRemove += serial; lines += "$serial: not this vehicle's (removed)" }
                    "SAFETY_KIT_SERIAL_REQUIRED"       -> { toRemove += serial; lines += "Empty serial (removed)" }
                    "SAFETY_KIT_DEVICE_TYPE_INVALID"   -> {
                        val idx = safetyKitScans.indexOfFirst { normalize(it.serialNo) == serial }
                        if (idx >= 0) safetyKitScans[idx] = safetyKitScans[idx].copy(deviceType = null)
                        lines += "$serial: item type cleared"
                    }
                    "SAFETY_KIT_DEVICE_TYPE_NEEDED"    -> {
                        // remove it; the operator scans it again and picks the item type
                        toRemove += serial
                        lines += "$serial: scan again and choose the item type"
                    }
                    else -> lines += "$serial: ${r.optString("reason")}"
                }
            }
            safetyKitScans.removeAll { normalize(it.serialNo) in toRemove }
            "Scans rejected, nothing saved:\n" + lines.joinToString("\n") + "\n\nPress Save again."
        } catch (e: Exception) {
            "Some scans were rejected. Nothing was saved."
        }
    }

    // ------------------------------------------------------------------
    // UI
    // ------------------------------------------------------------------
    private fun render() {
        val kit = safetyKit
        val items = kit?.items.orEmpty()

        // scanned per type: from the draft while PENDING, from the server once finished
        val rows = items.map { item ->
            val type = item.deviceType.orEmpty()
            val expected = item.expected ?: item.serials.orEmpty().size
            val scanned = if (kit?.finished == true) (item.scanned ?: 0)
            else countScanned(type, item.serials.orEmpty().mapNotNull { it.serialNo })
            SafetyKitRow(type, item.label ?: type, expected, scanned.coerceAtMost(expected))
        }
        adapter.submitList(rows)

        val total = rows.sumOf { it.expected }
        val done = rows.sumOf { it.scanned }
        binding.tvProgressCount.text = "$done/$total"
        binding.progressRing.setProgressCompat(if (total == 0) 0 else done * 100 / total, true)

        binding.tvEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE

        val remaining = total - done
        val finished = kit?.finished == true
        when {
            kit == null -> setSaveButton("Load the checklist first", enabled = false)
            finished -> setSaveButton("Back to trips", enabled = true)
            remaining > 0 -> setSaveButton("Scan $remaining more to save", enabled = false)
            else -> setSaveButton("Save checklist", enabled = true)
        }
        // the button stays clickable when items are left: Finish is allowed, missing items are recorded
        binding.btnSave.isClickable = kit != null
    }

    /** Scans in the draft that belong to this item type. */
    private fun countScanned(type: String, serials: List<String>): Int {
        val set = serials.map { normalize(it) }.toSet()
        return safetyKitScans.count { s ->
            normalize(s.serialNo) in set && (s.deviceType == null || s.deviceType == type)
        }
    }

    private fun totalExpected() = safetyKit?.items.orEmpty().sumOf { it.expected ?: it.serials.orEmpty().size }
    private fun totalScanned() = safetyKit?.items.orEmpty().sumOf { item ->
        countScanned(item.deviceType.orEmpty(), item.serials.orEmpty().mapNotNull { it.serialNo })
            .coerceAtMost(item.expected ?: Int.MAX_VALUE)
    }

    private fun setSaveButton(text: String, enabled: Boolean) {
        binding.btnSave.text = text
        binding.btnSave.setBackgroundResource(
            if (enabled) R.drawable.bg_vs_btn_enabled else R.drawable.bg_vs_btn_disabled
        )
    }

    private fun showStage(stage: String?) {
        if (stage == "END") {
            binding.tvTitle.text = "Unload kit checklist"
            binding.tvStageChip.text = "Destination · After unloading"
            binding.tvStageInfo.text =
                "Scan every kit item after unloading. The trip can be completed once the checklist is saved."
        } else {
            binding.tvTitle.text = "Load kit checklist"
            binding.tvStageChip.text = "Origin · Before loading"
            binding.tvStageInfo.text =
                "Scan every kit item before loading starts. Box loading stays locked until the checklist is saved."
        }
    }

    private fun showTripSub(vehicleNo: String) {
        val route = if (source.isNotEmpty() || destination.isNotEmpty()) "$source → $destination" else ""
        binding.tvTripSub.text = listOf(vehicleNo, route).filter { it.isNotBlank() }.joinToString(" · ")
        binding.tvTripSub.visibility = if (binding.tvTripSub.text.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private fun showEmpty(msg: String) {
        binding.tvEmpty.text = msg
        binding.tvEmpty.visibility = View.VISIBLE
    }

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
    // Draft: scans survive an app restart until ATOM acknowledges the finish
    // ------------------------------------------------------------------
    private fun draftKey(): String = "SAFETY_KIT_DRAFT_${tripId}_${safetyKit?.checkId ?: 0}"

    private fun saveDraft() {
        if (safetyKit?.checkId == null) return
        AtomOpsApp.savePreferences(draftKey(), gson.toJson(safetyKitScans))
    }

    private fun loadDraft() {
        safetyKitScans.clear()
        val json = AtomOpsApp.getPreferences(draftKey(), "")
        if (json.isBlank()) return
        try {
            val type = object : TypeToken<List<SafetyKitScan>>() {}.type
            val saved: List<SafetyKitScan> = gson.fromJson(json, type) ?: emptyList()
            safetyKitScans.addAll(saved)
        } catch (e: Exception) {
            clearDraft()
        }
    }

    private fun clearDraft() {
        safetyKitScans.clear()
        AtomOpsApp.savePreferences(draftKey(), "")
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------
    /** Upper case, spaces removed: same rule the server uses. */
    private fun normalize(s: String) = s.uppercase(Locale.US).replace(" ", "")

    /** Reads {"errorCode": "...", "detail": "..."} from an error body. */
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

    private fun safetyKitMessage(code: String, detail: String): String = when (code) {
        "SAFETY_KIT_VEHICLE_NOT_IN_ORBIT" -> "Vehicle is not in ORBIT. Contact the fleet desk."
        "SAFETY_KIT_CHECK_UNAVAILABLE"    -> "Could not check the kit. Try again."
        "SAFETY_KIT_WRONG_BRANCH"         -> detail                       // names the branch
        "SAFETY_KIT_NOT_DUE"              -> "Safety kit is not due now. Reload the trip list."
        "SAFETY_KIT_NOTHING_TO_SCAN"      -> "This vehicle has no safety kit."
        "SAFETY_KIT_CHECK_OFF"            -> "Safety kit check is switched off."
        "SAFETY_KIT_STAGE_FINISHED"       -> "Safety kit was already finished. Reloading."
        "SAFETY_KIT_CHECK_SUPERSEDED"     -> "Vehicle changed. Please scan the kit again."
        "SAFETY_KIT_STAGE_MISMATCH"       -> "Checklist changed. Reloading."
        else -> detail
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) textToSpeech.language = Locale.US
    }

    private fun speak(text: String) {
        try {
            textToSpeech.speak(text.lowercase(Locale.US),
                TextToSpeech.QUEUE_FLUSH, null, null)
        } catch (e: Exception) { }
    }

    override fun onDestroy() {
        DismissDialog()
        textToSpeech.stop()
        textToSpeech.shutdown()
        super.onDestroy()
    }
}
