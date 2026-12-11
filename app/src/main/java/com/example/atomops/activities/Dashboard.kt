package com.example.atomops.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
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
import com.example.atomops.database.daos.AcessBranchesDao
import com.example.atomops.databinding.ActivityDashboardBinding
import com.example.atomops.dialogs.DockYardBottomSheet
import kotlinx.coroutines.launch

class Dashboard : AppCompatActivity() {
     lateinit var binding: ActivityDashboardBinding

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
         binding= DataBindingUtil.setContentView(this,R.layout.activity_dashboard)
         dao = (application as AtomOpsApp).database.acessBranchesDao()
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootDashboard)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
         //startActivity(Intent(this, VehicleSafety::class.java))
     //   AtomOpsApp.savePreferences(Constants.BCODE,"1315")
        loadBranches()

         setclick()

    }

    override fun onResume() {
        super.onResume()
        setText()
    }
     private fun setText(){
        binding.tvname.text="Hi,"+ AtomOpsApp.getPreferences(Constants.EMPNAME,"")
        binding.tvbranch.text= AtomOpsApp.getPreferences(Constants.BCODE,"")+", "+ AtomOpsApp.getPreferences(Constants.BNAME,"")
    }

     private fun setclick() {
         binding.ivGreeting.setOnClickListener {
             startActivity(Intent(this, MyProfile::class.java))
         }
         binding.ivProfile.setOnClickListener {
             startActivity(Intent(this, MyProfile::class.java))
         }
         binding.ivVoiceSearch.setOnClickListener {
             startActivity(Intent(this, EncryptActvity::class.java))
         }

        binding.crdmidmile.setOnClickListener {
            startActivity(Intent(this,DocumentScan::class.java))
            //startActivity(Intent(this,MiddleMileAct::class.java))
        }
        binding.crdlocal.setOnClickListener {
            startActivity(Intent(this, LocalTripAct::class.java))
        }
        binding.crdyrdmgmt.setOnClickListener {
            DockYardBottomSheet { option ->
                when (option) {
                    DockYardBottomSheet.Option.GATE_OPERATIONS -> { /* open gate ops */
                   startActivity(Intent(this,GateOperationAct::class.java))
                    }

                    DockYardBottomSheet.Option.DOCK_MANAGEMENT -> { /* open dock mgmt */
                        startActivity(Intent(this, DockMgmtAct::class.java))
                    }
                }
            }.show(supportFragmentManager, DockYardBottomSheet.TAG)
          //  startActivity(Intent(this, YardMgmtAct::class.java))
        }
        binding.crdrequest.setOnClickListener {
            startActivity(Intent(this,ReqMngmtAct::class.java))
        }
        binding.navPrq.setOnClickListener {
            startActivity(Intent(this,PrqAct::class.java))
        }

        binding.navTrips.setOnClickListener {
           startActivity(Intent(this,AllTripsAct::class.java))
            //startActivity(Intent(this,AllTripsAct::class.java))
        }
        binding.loadunload.setOnClickListener {
           startActivity(Intent(this, LoadingUnloading::class.java))
            //startActivity(Intent(this,AllTripsAct::class.java))
        }

        binding.navProfile.setOnClickListener {
            startActivity(Intent(this, MyProfile::class.java))

        }

    }
    private fun loadBranches() {
        lifecycleScope.launch {
            val list = dao.getAll()                       // List<AcessBranches>
            val labels = list.map { it.branch }

            if (list.isEmpty()) {
                binding.spBranches.isEnabled = false
                binding.spBranches.adapter = branchAdapter(listOf("No branches"))
                return@launch
            }

            binding.spBranches.isEnabled = true
            binding.spBranches.adapter = branchAdapter(labels)

            // 1. Find the saved branch
            val saved = AtomOpsApp.getPreferences(Constants.BCODE, "")
            val index = list.indexOfFirst { it.branch.trim() == saved.trim() }

            // 2. Select it BEFORE attaching the listener
            if (index >= 0) binding.spBranches.setSelection(index, false)

            // 3. Attach the listener after, so the initial selection doesn't trigger it
            binding.spBranches.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?, view: View?, position: Int, id: Long
                    ) {
                        val selected = list[position]
                        AtomOpsApp.savePreferences(Constants.BCODE, selected.branch)
                        // reload dashboard data for the selected branch here
                    }
                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
        }
    }

    private fun branchAdapter(items: List<String>) =
        ArrayAdapter(this, R.layout.item_branch_selected, items).apply {
            setDropDownViewResource(R.layout.item_branch_dropdown)
        }

}