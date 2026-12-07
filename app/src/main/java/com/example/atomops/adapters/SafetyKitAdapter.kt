package com.example.atomops.adapters

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.atomops.R

/** One row of the checklist: "label scanned / expected". */
data class SafetyKitRow(
    val deviceType: String,
    val label: String,
    val expected: Int,
    val scanned: Int
)

class SafetyKitAdapter : ListAdapter<SafetyKitRow, SafetyKitAdapter.VH>(DIFF) {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.ivKitIcon)
        val label: TextView = v.findViewById(R.id.tvKitLabel)
        val pills: LinearLayout = v.findViewById(R.id.llPills)
        val count: TextView = v.findViewById(R.id.tvKitCount)
        val countLabel: TextView = v.findViewById(R.id.tvKitCountLabel)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_safety_kit, parent, false))

    override fun onBindViewHolder(h: VH, position: Int) {
        val row = getItem(position)
        h.label.text = row.label
        h.icon.setImageResource(iconFor(row.deviceType))
        h.count.text = "${row.scanned}/${row.expected}"

        val done = row.expected > 0 && row.scanned >= row.expected
        h.count.setTextColor(Color.parseColor(if (done) "#16A34A" else "#4F46E5"))
        h.countLabel.text = if (row.expected == 0) "not on vehicle" else "scanned"

        // pills: one per expected item (capped so a big number doesn't overflow the row)
        h.pills.removeAllViews()
        val res = h.itemView.resources
        val pillW = res.getDimensionPixelSize(com.intuit.sdp.R.dimen._17sdp)
        val pillH = res.getDimensionPixelSize(com.intuit.sdp.R.dimen._8sdp)
        val pillGap = res.getDimensionPixelSize(com.intuit.sdp.R.dimen._3sdp)
        val shown = row.expected.coerceAtMost(12)
        for (i in 0 until shown) {
            val pill = View(h.itemView.context).apply {
                layoutParams = LinearLayout.LayoutParams(pillW, pillH).apply {
                    marginEnd = pillGap
                }
                setBackgroundResource(
                    if (i < row.scanned) R.drawable.bg_vs_pill_filled else R.drawable.bg_vs_pill_empty
                )
            }
            h.pills.addView(pill)
        }
        h.pills.visibility = if (shown == 0) View.GONE else View.VISIBLE
    }

    private fun iconFor(type: String): Int = when (type) {
        "RATCHET_BELT"    -> R.drawable.ic_vs_belt
        "SEPARATOR_SHEET" -> R.drawable.ic_vs_sheet
        "AIR_BAG"         -> R.drawable.ic_vs_box
        "CARGO_NET"       -> R.drawable.ic_vs_grid
        else              -> R.drawable.ic_vs_box
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SafetyKitRow>() {
            override fun areItemsTheSame(a: SafetyKitRow, b: SafetyKitRow) = a.deviceType == b.deviceType
            override fun areContentsTheSame(a: SafetyKitRow, b: SafetyKitRow) = a == b
        }
    }
}