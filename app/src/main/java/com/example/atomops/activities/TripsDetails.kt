package com.example.atomops.activities

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.atomops.AppProgressDialog
import com.example.atomops.AtomOpsApp
import com.example.atomops.Constants
import com.example.atomops.R
import com.example.atomops.UtilsK
import com.example.atomops.UtilsK.Companion.dialNumber
import com.example.atomops.adapters.DriverAdapter
import com.example.atomops.database.daos.BarcodeDao
import com.example.atomops.database.daos.TripDetailsDao
import com.example.atomops.database.daos.UserDao
import com.example.atomops.database.tables.BarcodeTable
import com.example.atomops.database.tables.TripDetailsTable
import com.example.atomops.database.tables.User
import com.example.atomops.databinding.ActivityTripsDetailsBinding
import com.example.atomops.networking.ApiClient
import com.example.atomops.networking.ServiceInterface
import com.example.atomops.utils.Utils
import kotlinx.coroutines.launch
import kotlin.jvm.java

class TripsDetails : AppCompatActivity() {
    lateinit var binding: ActivityTripsDetailsBinding
    //val db = (application as AtomOpsApp).database
    lateinit var userDao: UserDao //db.userDao()
    lateinit var tripDetailsDao: TripDetailsDao //db.userDao()
    lateinit var getbarcodedao: BarcodeDao //db.userDao()
    var tripId=""
    var currentstatus=""
    val appprogress: AppProgressDialog by lazy { AppProgressDialog(this) }
    var code=""
    var manifiselistcount=0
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
     var tripdestination=""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding= DataBindingUtil.setContentView(this,R.layout.activity_trips_details)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        "currentstatus"
        binding.tvTripStatus.setText(intent.getStringExtra("currentstatus"))
        binding.ivBack.setOnClickListener { finish() }
        currentstatus=intent.getStringExtra("currentstatus").toString()
        userDao = (application as AtomOpsApp).database.userDao()
        getbarcodedao = (application as AtomOpsApp).database.getBarcodeDao()
        tripDetailsDao = (application as AtomOpsApp).database.tripDetailDao()
        binding.ivProfile.setOnClickListener {
            startActivity(Intent(this, MyProfile::class.java))
        }
       /* lifecycleScope.launch {

            val user = userDao.insertUser(User(firstName = "John", lastName = "Doe"))   // suspend function in DAO
            val users = userDao.getAll()
            println(users)
        }*/
        tripId=intent.getStringExtra("tripid").toString()
        binding.tvTripId.text=tripId

        getTripDetails(tripId)
        binding.btnStartLoading.setOnClickListener {
            if(currentstatus.equals("GATE_IN")){//UNLOADING
                startActivity(Intent(this, UnloadingAct::class.java).putExtra("currentstatus",currentstatus).putExtra("tripid",intent.getStringExtra("tripid")).putExtra("tripdestination",tripdestination).putExtra("SEAL",intent.getStringExtra("SEAL")))

            } else if(currentstatus.equals("PLANNED")){
                startActivity(Intent(this, DocumentScan::class.java).putExtra("currentstatus",currentstatus).putExtra("tripid",intent.getStringExtra("tripid")).putExtra("SEAL",intent.getStringExtra("SEAL")))
            }
            else{
                if(manifiselistcount==0){
                    Utils.showDialog(this, "error", "No Manifest Found for this Trip", R.drawable.ic_baseline_error_24)
                }
                else
                    startActivity(Intent(this,DocumentScan::class.java)
                        .putExtra("code",code)
                        .putExtra("currentstatus",currentstatus).
                        putExtra("tripid",intent.getStringExtra("tripid"))
                        . putExtra("vehicleNo",binding.tvVehicleNo.text.toString())
                        .putExtra("SEAL",intent.getStringExtra("SEAL")))

                   /* startActivity(Intent(this,LoadingAct::class.java)
                        .putExtra("code",code)
                        .putExtra("currentstatus",currentstatus).
                        putExtra("tripid",intent.getStringExtra("tripid"))
                        . putExtra("vehicleNo",binding.tvVehicleNo.text.toString())
                        .putExtra("SEAL",intent.getStringExtra("SEAL")))*/
            }
            finish()

        }
    }
    fun getTripDetails(tripid: String) {
        lifecycleScope.launch {
            ShowDailog()
            try {
                val resp = ApiClient.getRetrofitclient().create(ServiceInterface::class.java)
                    .getTripDetails("Bearer " + AtomOpsApp.getPreferences(Constants.JWTTOKEN, ""), tripid)
                DismissDialog()

                if (!resp.isSuccessful) {
                    Utils.showDialog(this@TripsDetails, "error", resp.errorMessage(), R.drawable.ic_baseline_error_24)
                    return@launch
                }

                val data = resp.body()?.data
                if (data == null) {
                    Utils.showDialog(this@TripsDetails, "error", "No trip data found", R.drawable.ic_baseline_error_24)
                    return@launch
                }

                // ---------------- Trip header ----------------
                val trip = data.trip
                binding.tvService.text   = trip?.routeType.orDash()
                binding.tvDock.text      = trip?.currentDockNo?.toString().orDash()   // null -> "-" (was showing "null")
                binding.tvVehicleNo.text = trip?.vehicleNo.orDash()
                binding.tvTripDate.text  = trip?.createdAt?.take(10).orDash()         // take() never crashes on short text
                tripdestination = trip?.destinationBranch.orEmpty()
                code = data.nextStep?.code.orEmpty()

                // ---------------- Manifests -> local DB ----------------
                val manifests = data.manifests.orEmpty()
                manifiselistcount = manifests.size

                for (m in manifests) {
                    val manifestNo = m.manifestNo ?: continue                        // no manifest no -> skip
                    for (d in m.dockets.orEmpty()) {
                        val docketNo = d.docketNo ?: continue                        // no docket no -> skip
                        if (!tripDetailsDao.existsDocket(docketNo)) {
                            tripDetailsDao.insert(
                                TripDetailsTable(
                                    manifeststatus      = m.status.orEmpty(),
                                    manifestNo          = manifestNo,
                                    legSequence         = m.legSequence ?: 0,
                                    sourceBranch        = m.sourceBranch,
                                    destinationBranch   = m.destinationBranch,
                                    cnCount             = m.cnCount ?: 0,
                                    boxCountTotal       = m.boxCountTotal ?: 0,          // was legSequence (wrong field)
                                    status              = m.status,
                                    boxesScanned        = m.boxesScanned ?: 0,
                                    boxesUnloaded       = m.boxesUnloaded ?: 0,
                                    tripId              = tripid,
                                    docketNo            = docketNo,
                                    boxes               = d.boxes ?: 0,
                                    weightKg            = d.weightKg?.toDouble() ?: 0.0,
                                    serviceMode         = d.serviceMode,
                                    agingHours          = d.agingHours ?: 0,
                                    documentStatus      = d.documentStatus,
                                    missingMarkedAt     = d.missingMarkedAt?.toString(),  // null stays null, not "null"
                                    missingMarkedBy     = d.missingMarkedBy?.toString(),
                                    fragile             = d.fragile ?: false,
                                    weightCheckRequired = d.weightCheckRequired ?: false,
                                    liquidOil           = d.liquidOil ?: false,
                                    loadingOrder        = m.loadingOrder
                                )
                            )
                        } else {
                            tripDetailsDao.updaterunningManifestStatus(manifestNo, m.status.orEmpty())
                        }
                    }
                }

                // ---------------- Drivers ----------------
                binding.rvDrivers.layoutManager = LinearLayoutManager(this@TripsDetails)
                binding.rvDrivers.adapter = DriverAdapter(data.drivers.orEmpty()) { driver ->
                    driver.driverMobile?.takeIf { it.isNotBlank() }?.let { dialNumber(this@TripsDetails, it) }
                }

                // ---------------- Route ----------------
                val route = data.route
                binding.tvOriginCode.text      = route?.sourceBranch.orDash()
                binding.tvIntermediateCode.text =
                    route?.touchPointCodes.orEmpty().joinToString(", ").orDash()   // [] -> "-" (was showing "[]")
                binding.tvDestinationCode.text = route?.destinationBranch.orDash()

            } catch (e: Exception) {
                DismissDialog()
                Utils.gettrycatcherror(this@TripsDetails, e)
            }
        }
    }

    /** null, blank or "null" -> "-" */
    private fun String?.orDash(): String =
        this?.takeIf { it.isNotBlank() && it != "null" } ?: "-"
    /*fun getTripDetails(tripid:String){
        lifecycleScope.launch {
            ShowDailog()
           try {
               val resp=ApiClient.getRetrofitclient().create(ServiceInterface::class.java).getTripDetails("Bearer "+ AtomOpsApp.getPreferences(
                   Constants.JWTTOKEN,""),tripid)
               if(resp.code()==200 )
               {
                   DismissDialog()

                   val data=resp.body()?.data
                   binding.tvService.setText(data?.trip?.routeType)
                   binding.tvDock.setText(data?.trip?.currentDockNo.toString() ?: "--") //setT
                   binding.tvVehicleNo.setText(data?.trip?.vehicleNo)
                   tripdestination=data!!.trip.destinationBranch
                  code= data.nextStep.code
                   binding.tvTripDate.text=data?.trip?.createdAt?.substring(0,11)
                   manifiselistcount=data!!.manifests.size
                   for (i in data!!.manifests) {
                       for (j in i.dockets) {
                           val exists = tripDetailsDao.existsDocket(j.docketNo)
                           if (!exists) {
                               tripDetailsDao.insert(
                                   TripDetailsTable(
                                       manifeststatus = i.status,
                                       manifestNo = i.manifestNo,
                                       legSequence = i.legSequence,
                                       sourceBranch = i.sourceBranch,
                                       destinationBranch = i.destinationBranch,
                                       cnCount = i.cnCount,
                                       boxCountTotal = i.legSequence, // Verify this field
                                       status = i.status,
                                       boxesScanned = i.boxesScanned,
                                       boxesUnloaded = i.boxesUnloaded,
                                       tripId = tripid,
                                       docketNo = j.docketNo,
                                       boxes = j.boxes,
                                       weightKg = j.weightKg.toDouble(),
                                       serviceMode = j.serviceMode,
                                       agingHours = j.agingHours,
                                       documentStatus = j.documentStatus,
                                       missingMarkedAt = j.missingMarkedAt.toString(),
                                       missingMarkedBy = j.missingMarkedBy.toString(), fragile = j.fragile,
                                       weightCheckRequired = j.weightCheckRequired,
                                       liquidOil = j.liquidOil,
                                       loadingOrder = i.loadingOrder
                                   )
                               )
                           }
                           else {
                               tripDetailsDao.updaterunningManifestStatus(i.manifestNo,i.status)
                           }
                       }
                   }

                   val docketlist = tripDetailsDao.getByTrip(tripId)
                   for(k in docketlist){
                       for (i in 1..k.boxes.toInt()) {
                           val boxNo = k.docketNo + Utils.formatNumber(i).toString()

                       }
                   }

                   binding.rvDrivers.layoutManager = LinearLayoutManager(this@TripsDetails)
                   val drivers = resp.body()?.data?.drivers.orEmpty()
                   binding.rvDrivers.adapter = DriverAdapter(drivers) { driver ->
                       driver.driverMobile?.let { dialNumber(this@TripsDetails,it) }
                   }

                   binding.tvOriginCode.setText(data.route.sourceBranch)
                   binding.tvIntermediateCode.setText(data.route.touchPointCodes.toString())
                   binding.tvDestinationCode.setText(data.route.destinationBranch)




                   // binding.tvDriverName.setText(data?.trip?.d)
               }
               else {
                   Utils.geterrormessagewithcode(this@TripsDetails,resp.code(),"")
                   DismissDialog()
               }
           }catch (e: Exception){
               Utils.gettrycatcherror(this@TripsDetails,e)
               DismissDialog()
           }
        }
    }*/

}