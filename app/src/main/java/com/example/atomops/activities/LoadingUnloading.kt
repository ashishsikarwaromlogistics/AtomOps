package com.example.atomops.activities

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.atomops.AppProgressDialog
import com.example.atomops.AtomOpsApp
import com.example.atomops.Constants
import com.example.atomops.CustomProgress2
import com.example.atomops.R
import com.example.atomops.UtilsK
import com.example.atomops.adapters.TripAdapter
import com.example.atomops.database.daos.BarcodeDao
import com.example.atomops.databinding.ActivityLoadingUnloadingBinding
import com.example.atomops.dialogs.AddSealBottomSheet
import com.example.atomops.models.dispatch.Checklist
import com.example.atomops.models.dispatch.DispatchMod
import com.example.atomops.models.safetykit.SafetyKit
import com.example.atomops.models.seal.SealMod
import com.example.atomops.models.trips.Item
import com.example.atomops.networking.ApiClient
import com.example.atomops.networking.ServiceInterface
import com.example.atomops.utils.Utils
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import kotlin.jvm.java

class LoadingUnloading : AppCompatActivity() {
    lateinit var binding: ActivityLoadingUnloadingBinding
    lateinit var cp: CustomProgress2
    private lateinit var adapter: TripAdapter

    private val allTrips = mutableListOf<Item>()
    private var selectedTab = "All Trips"
    private var selectedStatus = ""
    private var query = ""
    private var currentstatus="ALL"

    // ---- pagination ----
    private val PAGE_SIZE = 20           // set to 5 temporarily to test paging with few trips
    private var currentPage = 1
    private var isLoading = false
    private var isLastPage = false
    private var totalTrips = 0           // "total" from the API response
    private var searchText = ""          // "" = normal list, otherwise filter API with this text
    private var loadJob: Job? = null     // cancelled when a new page-1 load starts (tab switch / search)
    private var requestId = 0            // only the latest request may update the list / loaders
    private var firstResume = true       // onCreate already loads; skip the onResume right after it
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

    // Tab title -> status value sent to the API (adjust to what your backend expects)
    private val tabStatusMap = linkedMapOf(
        "All Trips" to "",
        "Loading" to "CREATED",
        "Unloading" to "GATE_IN",
        "PLANNED" to "PLANNED",
        "Completed" to "COMPLETED"

    )

    private lateinit var barcode_dao: BarcodeDao
    // Created once, reused everywhere
    private val api: ServiceInterface by lazy {
        ApiClient.getRetrofitclient().create(ServiceInterface::class.java)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = DataBindingUtil.setContentView(this, R.layout.activity_loading_unloading)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        barcode_dao = (application as AtomOpsApp).database.getBarcodeDao()
        setupToolbar()
        setupTabs()
        setupList()
        binding.ivProfile.setOnClickListener {
            startActivity(Intent(this, MyProfile::class.java))
        }
        binding.ivBack.setOnClickListener { finish() }
        // Initial load (first tab). The tab listener is added after the first tab
        // is selected, so it does not fire a duplicate call.
        loadIfOnline(selectedStatus)

        binding.ivSearch.setOnClickListener {
            val text = binding.etSearch.text.toString()
            if (text.length > 10) {
                if (Utils.haveInternet(this)) {
                    searchText = text
                    fliterdata(text, 1)
                } else {
                    showNoInternet()
                }
            } else {
                Utils.showDialog(
                    this, "error", "please enter valid trip id",
                    R.drawable.ic_baseline_error_24
                )
            }
        }


        binding.etSearch.addTextChangedListener(object : TextWatcher {

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                if (s.isNullOrEmpty()) {
                    loadIfOnline(selectedStatus)
                }
            }
        })


    }



    /** Every time the screen comes back (from TripsDetails, DocumentScan, ...) reload the list. */
    override fun onResume() {
        super.onResume()
        if (firstResume) { firstResume = false; return }   // first load is done in onCreate
        if (!Utils.haveInternet(this)) return
        // silent = keep the current list on screen, no full-screen loader -> feels instant
        if (searchText.isEmpty()) LoadData(selectedStatus, 1, silent = true)
        else fliterdata(searchText, 1, silent = true)
    }

    private fun setupToolbar() {
        cp = CustomProgress2(this)
        binding.ivBack.setOnClickListener { finish() }
        binding.ivSearchTop.setOnClickListener {
            binding.etSearch.requestFocus()
        }
        binding.btnFilter.setOnClickListener {
            Toast.makeText(this, "Filter clicked", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupTabs() {
        tabStatusMap.keys.forEach {
            binding.tabLayout.addTab(binding.tabLayout.newTab().setText(it))
        }
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                selectedTab = tab.text.toString()
                selectedStatus = tabStatusMap[selectedTab] ?: "CREATED"

                // reset search when switching tabs
                binding.etSearch.text?.clear()
                query = ""

                // API hit on tab select
                loadIfOnline(selectedStatus)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}

            override fun onTabReselected(tab: TabLayout.Tab) {
                // tap the same tab again to refresh
                onTabSelected(tab)
            }
        })
    }

    private fun setupList() {
        adapter = TripAdapter(
            //PLANNED,CREATED,READY_FOR_DISPATCH,GATE_OUT_IN_TRANSIT,GATE_IN,COMPLETED,CANCELLED
            onItemClick = { trip ->

                  if( trip.workHere.scanMode.equals("SAFETY_KIT")){
                startActivity(Intent(this, VehicleSafety::class.java).putExtra("tripid", trip.tripNo))
                }
                  else if( trip.workHere.scanMode.equals("MARK_READY")){
                      showReadyForDispatchDialog(trip.tripNo)

                  }
                else if(trip.status.equals("PLANNED")){
                    startActivity(
                        Intent(this, TripsDetails::class.java)
                            .putExtra("currentstatus",trip.status)
                             .putExtra("tripid", trip.tripNo)
                            .putExtra("SEAL", "NO")
                    )
                   /* startActivity(
                        Intent(this, DocumentScan::class.java).putExtra("currentstatus","CREATED").putExtra("tripid", trip.tripNo)
                    )*/
                }
                else if(trip.workHere.scanMode.equals("OFFLOAD")){
                    startActivity(Intent(this, OffLoadAct::class.java).putExtra("currentstatus","OFFLOAD").putExtra("tripid", trip.tripNo))
                }
                else if(trip.status.equals("READY_FOR_DISPATCH")){
                    Utils.showDialog(this@LoadingUnloading,"error","This trip is already ready for dispatch. No further dispatch action is required.",R.drawable.ic_baseline_error_24)
                }
                else if( trip.workHere.scanMode.equals("NONE")){
                    if(trip.status.equals("CREATED")){
                        if(trip.myRoles.contains("LOADER"))
                        {
                        startActivity(
                            Intent(this, TripsDetails::class.java).putExtra("currentstatus",currentstatus).putExtra("tripid", trip.tripNo)
                        )}
                    else     Utils.showDialog(this@LoadingUnloading,"error","You are not authorized to perform loading for this trip",R.drawable.ic_baseline_error_24)

                    }
                   else  Utils.showDialog(this@LoadingUnloading,"error","Work already completed in this Trip",R.drawable.ic_baseline_error_24)
                }

                else if( trip.workHere.scanMode.equals("SEAL")){
                      addseal(trip.tripNo)//if this is not work you can use this
                          //you can also deete data after seal
                  /*  if(trip.workHere.loadManifests.isNotEmpty() && trip.workHere.unloadManifests.isNotEmpty()){
                        if(trip.myRoles.contains("LOADER"))
                        {
                            startActivity(
                                Intent(this, TripsDetails::class.java).putExtra("currentstatus","CREATED")
                                    .putExtra("tripid", trip.tripNo)
                                    .putExtra("SEAL", "YES")
                            )
                        }
                        else{
                            Utils.showDialog(this@LoadingUnloading,"error","You are not authorized to perform loading for this trip",R.drawable.ic_baseline_error_24)
                        }
                    }
                    else if(trip.workHere.loadManifests.isEmpty() && trip.workHere.unloadManifests.isEmpty()){
                        if(trip.myRoles.contains("LOADER"))
                        {
                            startActivity(
                                Intent(this, TripsDetails::class.java).putExtra("currentstatus","CREATED")
                                    .putExtra("tripid", trip.tripNo)
                                    .putExtra("SEAL", "YES")
                            )
                        }
                        else{
                            Utils.showDialog(this@LoadingUnloading,"error","You are not authorized to perform loading for this trip",R.drawable.ic_baseline_error_24)
                        }
                    }
                    else {
                        if(trip.myRoles.contains("UNLOADER"))
                            startActivity(
                                Intent(this, DocuementUnload::class.java)
                                    .putExtra("currentstatus","GATE_IN").
                                    putExtra("tripid", trip.tripNo)
                                    .putExtra("SEAL", "YES")
                            ) else
                            Utils.showDialog(this@LoadingUnloading,"error","You are not authorized to perform unloading for this trip",R.drawable.ic_baseline_error_24)

                    }*/
                }

                else if( trip.workHere.scanMode.equals("LOAD")){
                    if(trip.myRoles.contains("LOADER"))
                    {
                        startActivity(
                            Intent(this, TripsDetails::class.java).putExtra("currentstatus","CREATED").
                            putExtra("tripid", trip.tripNo)
                                .putExtra("SEAL", "NO")
                        )
                    }
                    else{
                        Utils.showDialog(this@LoadingUnloading,"error","You are not authorized to perform loading for this trip",R.drawable.ic_baseline_error_24)
                    }
                   /* startActivity(
                        Intent(this, TripsDetails::class.java).putExtra("currentstatus","CREATED").putExtra("tripid", trip.tripNo)
                    )*/
                    //  Utils.showDialog(this@LoadingUnloading,"error","Work already completed in this Trip",R.drawable.ic_baseline_error_24)
                }
                else if( trip.workHere.scanMode.equals("UNLOAD")){
                    if(trip.myRoles.contains("UNLOADER"))
                    startActivity(
                        Intent(this, DocuementUnload::class.java).putExtra("currentstatus","GATE_IN").
                        putExtra("tripid", trip.tripNo)
                            .putExtra("SEAL", "NO")
                    ) else
                        Utils.showDialog(this@LoadingUnloading,"error","You are not authorized to perform unloading for this trip",R.drawable.ic_baseline_error_24)


                    /*startActivity(
                        Intent(this, TripsDetails::class.java).putExtra("currentstatus","GATE_IN").putExtra("tripid", trip.tripNo)
                    )*/
                    //    Utils.showDialog(this@LoadingUnloading,"error","Work already completed in this Trip",R.drawable.ic_baseline_error_24)
                }
                else if(trip.status.equals("CANCELLED")){
                    Utils.showDialog(this@LoadingUnloading,"error","This trip has been cancelled. No further actions can be performed.",R.drawable.ic_baseline_error_24)
                }
                else if(trip.status.equals("COMPLETED")){
                    Utils.showDialog(this@LoadingUnloading,"error","This trip has already been completed. No further changes are allowed.",R.drawable.ic_baseline_error_24)

                }
                else if(trip.status.equals("GATE_OUT_IN_TRANSIT")){
                    Utils.showDialog(this@LoadingUnloading,"error","This trip has already passed the gate and is currently in transit.",R.drawable.ic_baseline_error_24)

                }
                else if(trip.status.equals("GATE_IN")){

                    startActivity(
                        Intent(this, TripsDetails::class.java).putExtra("currentstatus","GATE_IN").putExtra("tripid", trip.tripNo)
                    )
                }
                else if(trip.status.equals("CREATED")){
                    startActivity(
                        Intent(this, TripsDetails::class.java).putExtra("currentstatus",currentstatus).putExtra("tripid", trip.tripNo)
                    )
                }
                //
                else
                    Utils.showDialog(this@LoadingUnloading,"error","Trip Status is "+trip.status,R.drawable.ic_baseline_error_24)

                /*startActivity(
                    Intent(this, TripsDetails::class.java).putExtra("currentstatus",currentstatus).putExtra("tripid", trip.tripNo)
                )*/
                Toast.makeText(this, trip.tripNo, Toast.LENGTH_SHORT).show()
            },
            onMoreClick = { trip, anchor ->

                PopupMenu(this, anchor).apply {

                    menu.add("Loading Document Scan")
                    menu.add("Unloading Document Scan")

                    setOnMenuItemClickListener { item ->

                        when (item.title.toString()){

                            "Loading Document Scan" -> {

                                when (trip.status) {



                                    "PLANNED", "CREATED" ,"GATE_IN"-> {
                                        startActivity(
                                            Intent(
                                                this@LoadingUnloading,
                                                DocumentScan::class.java
                                            ).apply {
                                                putExtra("currentstatus", trip.status)
                                                putExtra("tripid", trip.tripNo)
                                            }
                                        )
                                    }

                                    else -> {
                                        Utils.showDialog(
                                            this@LoadingUnloading,
                                            "error",
                                            "Invalid Status",
                                            R.drawable.ic_baseline_error_24
                                        )
                                    }
                                }
                            }

                            "Unloading Document Scan" -> {
                                startActivity(Intent(this@LoadingUnloading, DocuementUnload::class.java).apply {
                                    putExtra("tripid", trip.tripNo)
                                })
                                // Add unloading document scan logic here
                            }
                        }

                        true
                    }

                    show()
                }

            }
        )
        val lm = LinearLayoutManager(this)
        binding.rvTrips.layoutManager = lm
        binding.rvTrips.adapter = adapter

        // Load the next page when the user is 5 rows from the bottom
        binding.rvTrips.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            // user drags at the very end: onScrolled is NOT called when the list can't move
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (!rv.canScrollVertically(1)) {
                    Log.d("Pagination", "end of list: isLoading=$isLoading isLastPage=$isLastPage page=$currentPage shown=${allTrips.size} total=$totalTrips")
                    if (!isLoading && !isLastPage) loadNextPage()
                }
            }

            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || isLoading || isLastPage) return
                val lastVisible = lm.findLastVisibleItemPosition()
                if (lastVisible >= lm.itemCount - 5 || !rv.canScrollVertically(1)) loadNextPage()
            }
        })
    }

    private fun loadNextPage() {
        Log.d("Pagination", "loadNextPage -> page ${currentPage + 1}")
        if (!Utils.haveInternet(this)) { Log.d("Pagination", "no internet -> page not requested"); return }
        if (searchText.isEmpty()) LoadData(selectedStatus, currentPage + 1)
        else fliterdata(searchText, currentPage + 1)
    }

    // Server already returns trips for the selected status,
    // so only the local search text is applied here.
    private fun applyFilters() {
        val filtered = allTrips.filter { trip ->
            query.isEmpty() || trip.tripNo.contains(query, true)
        }
        adapter.submitList(filtered)
        binding.tvEmpty.visibility =
            if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadIfOnline(status: String) {
        if (Utils.haveInternet(this)) {
            currentstatus=status
            searchText = ""
            LoadData(status, 1)
        } else {
            showNoInternet()
        }
    }

    private fun showNoInternet() {
        Utils.showDialog(
            this, "error", "NO Internet Connection",
            R.drawable.ic_baseline_error_24
        )
    }

    /** page 1 = fresh list (tab / pull), page > 1 = append (scroll). */
    private fun LoadData(status: String, page: Int = 1, silent: Boolean = false) {
        if (page > 1 && (isLoading || isLastPage)) return
        startLoading(page, silent)
        val myId = ++requestId

        loadJob = lifecycleScope.launch {
            try {
                val auth = "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, "")
                val comp = AtomOpsApp.getPreferences(Constants.COMP_CODE, "").toIntOrNull() ?: 0
                val branch = AtomOpsApp.getPreferences(Constants.BCODE, "").toIntOrNull() ?: 0

                Log.d("Pagination", "LoadData status='$status' page=$page size=$PAGE_SIZE")
                val resp = if (status.equals("")) api.getAllTrips(auth,
                    AtomOpsApp.getPreferences(Constants.EMP_CODE_N,""),comp, branch, page, PAGE_SIZE)
                else api.getTrips(auth,AtomOpsApp.getPreferences(Constants.EMP_CODE_N,""), comp, status, branch, page, PAGE_SIZE)

                if (myId != requestId) return@launch   // a newer request (tab/search) replaced this one
                Log.d("Pagination", "response page=$page code=${resp.code()}")

                if (resp.isSuccessful) {
                    val data = resp.body()?.data
                    if (data != null) {
                        onPageLoaded(page, data.items, data.total)
                    } else if (page == 1) {
                        onPageLoaded(page, emptyList(), 0)
                        Utils.showDialog(this@LoadingUnloading, "error", "No data found", R.drawable.ic_baseline_error_24)
                    }
                } else {
                    try{
                        Utils.showDialog(this@LoadingUnloading, "error", resp.errorMessage(), R.drawable.ic_baseline_error_24)
                    }catch (e:Exception){
                        Utils.gettrycatcherror(this@LoadingUnloading,e)
                    }
                }

            } catch (e: CancellationException) {
                throw e                          // tab switched: old request dropped, no error
            } catch (e: Exception) {
                Toast.makeText(this@LoadingUnloading, e.localizedMessage ?: "Network error", Toast.LENGTH_SHORT).show()
            } finally {
                if (myId == requestId) stopLoading()   // a cancelled old request must not hide the new loader
            }
        }
    }

    private fun fliterdata(q: String, page: Int = 1, silent: Boolean = false) {
        if (page > 1 && (isLoading || isLastPage)) return
        startLoading(page, silent)
        val myId = ++requestId

        loadJob = lifecycleScope.launch {
            try {
                val auth = "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, "")
                val comp = AtomOpsApp.getPreferences(Constants.COMP_CODE, "").toIntOrNull() ?: 0
                val branch = AtomOpsApp.getPreferences(Constants.BCODE, "").toIntOrNull() ?: 0

                Log.d("Pagination", "fliterdata q='$q' status='$selectedStatus' page=$page size=$PAGE_SIZE")
                val resp = if (selectedStatus.equals("")) api.Allfiltertrips(auth, AtomOpsApp.getPreferences(Constants.EMP_CODE_N,""),comp, branch, page, PAGE_SIZE, q)
                else api.filtertrips(auth, AtomOpsApp.getPreferences(Constants.EMP_CODE_N,""),comp, selectedStatus, branch, page, PAGE_SIZE, q)

                if (myId != requestId) return@launch   // a newer request (tab/search) replaced this one
                Log.d("Pagination", "response page=$page code=${resp.code()}")

                if (resp.isSuccessful) {
                    val data = resp.body()?.data
                    if (data != null) {
                        if (page == 1 && data.items.isEmpty()) {
                            Utils.showDialog(
                                this@LoadingUnloading, "error",
                                resp.body()?.message?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: "No data found",
                                R.drawable.ic_baseline_error_24
                            )
                        }
                        onPageLoaded(page, data.items, data.total)
                    } else if (page == 1) {
                        onPageLoaded(page, emptyList(), 0)
                        Utils.showDialog(this@LoadingUnloading, "error", "No data found", R.drawable.ic_baseline_error_24)
                    }
                } else {
                    try{
                        Utils.showDialog(this@LoadingUnloading, "error", resp.errorMessage(), R.drawable.ic_baseline_error_24)
                    }catch (e:Exception){
                        Utils.gettrycatcherror(this@LoadingUnloading,e)
                    }
                }

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@LoadingUnloading, e.localizedMessage ?: "Network error", Toast.LENGTH_SHORT).show()
            } finally {
                if (myId == requestId) stopLoading()   // a cancelled old request must not hide the new loader
            }
        }
    }

    // ---- pagination helpers ----
    private fun startLoading(page: Int, silent: Boolean = false) {
        if (page == 1) {
            loadJob?.cancel()            // drop an older request (e.g. previous tab)
            currentPage = 1
            isLastPage = false
            if (!silent) cp.show()       // full-screen loader for the first page (not on resume refresh)
        } else {
            binding.pbLoadMore.visibility = View.VISIBLE   // small loader at the bottom
        }
        isLoading = true
    }

    private fun stopLoading() {
        isLoading = false
        cp.dismiss()
        binding.pbLoadMore.visibility = View.GONE
    }

    private fun onPageLoaded(page: Int, items: List<Item>, total: Int) {
        if (page == 1) allTrips.clear()
        // skip duplicates in case the server list shifted between pages
        val existing = allTrips.mapTo(HashSet()) { it.tripNo }
        allTrips.addAll(items.filter { it.tripNo !in existing })
        currentPage = page
        totalTrips = total
        // e.g. total = 13, size = 20 -> page 1 already has everything -> no more calls
        //      total = 45, size = 20 -> pages 1, 2, 3 are loaded, then it stops
        // Compare with what we REALLY have, not page * PAGE_SIZE:
        // if the server sends fewer rows per page than PAGE_SIZE (e.g. 10 of total 20),
        // "1 * 20 >= 20" wrongly said "last page" and page 2 was never requested.
        isLastPage = when {
            items.isEmpty() -> true
            total > 0       -> allTrips.size >= total
            else            -> items.size < PAGE_SIZE
        }
        applyFilters()
        Log.d("Pagination", "loaded page=$page got=${items.size} total=$total shown=${allTrips.size} lastPage=$isLastPage")

        // If the first page doesn't fill the screen the user can't scroll, so the
        // scroll listener never fires -> load the next page automatically.
        binding.rvTrips.post {
            if (!isLoading && !isLastPage && !binding.rvTrips.canScrollVertically(1)) loadNextPage()
        }
    }

    private fun handleError(code: Int) {
        when (code) {
            401 -> showError("Session expired, please login again")
            403 -> showError("Access denied")
            in 500..599 -> showError("Server error, try again later")
            else -> showError("Something went wrong")
        }
    }

    private fun showError(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
    private fun showReadyForDispatchDialog(tripId:String) {
        val view = layoutInflater.inflate(R.layout.dialog_ready_dispatch, null)

        val vehicletype = view.findViewById<CheckBox>(R.id.vehicletype)
        val cbtarpaulin = view.findViewById<CheckBox>(R.id.cbtarpaulin)
        val cbLashingBelt = view.findViewById<CheckBox>(R.id.cbLashingBelt)
        val cbgps = view.findViewById<CheckBox>(R.id.cbgps)
        val digitallock = view.findViewById<CheckBox>(R.id.digitallock)
        val btnCancel = view.findViewById<Button>(R.id.btnCancel)
        val btnConfirm = view.findViewById<Button>(R.id.btnConfirm)

        val dialog = AlertDialog.Builder(this)
            .setView(view)
            .setCancelable(false)
            .create()

        btnCancel.setOnClickListener { dialog.dismiss()
            finish()
        }

        btnConfirm.setOnClickListener {
            val checklist = Checklist(
                digitallock.isChecked,
                cbgps.isChecked,
                cbLashingBelt.isChecked,
                cbtarpaulin.isChecked,
                vehicletype.isChecked
            )
            val mod = DispatchMod(
                AtomOpsApp.getPreferences(Constants.EMP_ID, ""),
                checklist,
                "GENERAL",
                AtomOpsApp.getPreferences(Constants.COMP_CODE, "").toInt()
            )


            lifecycleScope.launch {
                try {
                    ShowDailog()
                    val resp = ApiClient.getRetrofitclient()
                        .create(ServiceInterface::class.java)
                        .readyfordispatch(
                            "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""),
                            tripId,
                            mod
                        )

                    DismissDialog()

                    if (resp.isSuccessful) {
                        val body = resp.body()
                        if (body?.status == "SUCCESS") {
                            dialog.dismiss()
                            Utils.showDialog(
                                this@LoadingUnloading, "Success", bodyMessage(body.message),
                                R.drawable.green_check, {

                                    /*startActivity(Intent(this@LoadingAct, VehicleSafety::class.java)
                                        .putExtra("tripid",tripId)
                                        .putExtra("source",tripId)
                                        .putExtra("destination",tripId)
                                        .putExtra("vehicleNo",intent.getStringExtra("vehicleNo").toString())

                                    )*/
                                   onResume()
                                }
                            )
                        } else {
                            showError(bodyMessage(body?.message))
                        }
                    } else {
                        showError(resp.errorMessage())
                    }
                } catch (e: Exception) {
                    DismissDialog()
                    Utils.gettrycatcherror(this@LoadingUnloading, e)
                }
            }
        }

        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.white)
    }
    private fun bodyMessage(msg: Any?): String =
        msg?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: GENERIC_ERROR

    fun addseal(tripid: String) {
        AddSealBottomSheet { sealNumber ->
            captureAndUpload { path, success ->
                if (success && path != null) {
                    if (Utils.haveInternet(this@LoadingUnloading)) closeSeal(tripid,sealNumber, path)
                    Log.d("Upload", "Done, document id: $path")
                } else {
                    Log.d("Upload", "Failed or cancelled")
                }
            }
        }.show(supportFragmentManager, AddSealBottomSheet.TAG)
    }
    fun captureAndUpload(onComplete: (path: String?, success: Boolean) -> Unit) {
        onUploadComplete = onComplete
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) openCamera()
        else permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    private var photoFile: File? = null
    private val cameraLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val file = photoFile
            if (success && file != null && file.exists()) {
                uploadImage(file)
            } else {
                Toast.makeText(this, "Capture cancelled", Toast.LENGTH_SHORT).show()
                onUploadComplete?.invoke(null, false)
                onUploadComplete = null
            }
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                openCamera()
            } else {
                if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                    showSettingsDialog()
                } else {
                    Toast.makeText(this, "Camera permission is required", Toast.LENGTH_LONG).show()
                }
                onUploadComplete?.invoke(null, false)
                onUploadComplete = null
            }
        }
    private var onUploadComplete: ((path: String?, success: Boolean) -> Unit)? = null
    private fun openCamera() {
        val dir = File(cacheDir, "images").apply { mkdirs() }
        val file = File(dir, "IMG_${System.currentTimeMillis()}.jpg")
        photoFile = file

        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        cameraLauncher.launch(uri)
    }
    private fun setLoading(isLoading: Boolean) {
        if (isLoading) ShowDailog() else DismissDialog()
    }
    private fun uploadImage(file: File) {
        lifecycleScope.launch {
            setLoading(true)
            try {
                // heavy work off the main thread
                val compressed = withContext(Dispatchers.IO) { UtilsK.compressImage(file) }

                val body = compressed.asRequestBody("image/jpeg".toMediaTypeOrNull())
                val part = MultipartBody.Part.createFormData("file", compressed.name, body)

                val response = ApiClient.getRetrofitclient()
                    .create(ServiceInterface::class.java)
                    .uploadDocument(
                        auth = "Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""),
                        templateCode = "PHOTOGRAPH",
                        isLinked = true,
                        documentName = "MyDoc",
                        file = part
                    )

                setLoading(false)

                if (response.isSuccessful) {
                    val id = response.body()?.data?.id
                    if (!id.isNullOrBlank()) {
                        Toast.makeText(this@LoadingUnloading, "Uploaded successfully", Toast.LENGTH_SHORT).show()
                        onUploadComplete?.invoke(id, true)
                        onUploadComplete = null
                    } else {
                        // uploaded but no document id came back
                        showError(GENERIC_ERROR)
                    }
                } else {
                    showError(response.errorMessage())
                }
            } catch (e: Exception) {
                setLoading(false)
                Utils.gettrycatcherror(this@LoadingUnloading, e)
            } finally {
                setLoading(false)
                // runs the callback with failure only if the success path did not already consume it
                onUploadComplete?.invoke(null, false)
                onUploadComplete = null
            }
        }
    }
    private fun showSettingsDialog() {
        AlertDialog.Builder(this)
            .setTitle("Camera permission needed")
            .setMessage("Please enable camera permission from app settings.")
            .setPositiveButton("Open Settings") { _, _ ->
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", packageName, null)
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
    fun closeSeal(tripid: String,sealNumber: String, photoUri: String) {
        ShowDailog()
        lifecycleScope.launch {
            try {
                val mod = SealMod(
                    AtomOpsApp.getPreferences(Constants.EMP_ID, ""),
                    AtomOpsApp.getPreferences(Constants.BCODE, ""),
                    photoUri,
                    sealNumber,
                    "PHYSICAL"
                )
                val resp = ApiClient.getRetrofitclient()
                    .create(ServiceInterface::class.java)
                    .loadingseal("Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""), tripid, mod)

                DismissDialog()

                if (resp.isSuccessful) {
                    Utils.showDialog(
                        this@LoadingUnloading, "Success",
                        bodyMessage(resp.body()?.message) + "\nReady for Dispatch?",
                        R.drawable.green_check,{
                            onResume()
                        }
                    )
                    deleteData(tripid)

                } else {
                    showError(resp.errorMessage())
                }
            } catch (e: Exception) {
                DismissDialog()
                Utils.gettrycatcherror(this@LoadingUnloading, e)
            }
        }
    }

    private fun deleteData(tripid: String) {
        lifecycleScope.launch {
            barcode_dao.deleteByTrip(tripid)
        }
    }
}