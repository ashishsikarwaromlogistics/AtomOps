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
import com.google.android.material.progressindicator.LinearProgressIndicator

/** State of one box on the offload screen. */
enum class OffloadBoxState { OFF, SCANNED, PENDING, BLOCKED }

data class OffloadBoxRow(
    val boxCode: String,
    val state: OffloadBoxState,
    val note: String = ""            // e.g. "at another branch", rejection message
)

data class OffloadDocketRow(
    val docketNo: String,
    val manifestNo: String,
    val customer: String,
    val boxes: List<OffloadBoxRow>
) {
    val expected get() = boxes.size
    val off get() = boxes.count { it.state == OffloadBoxState.OFF }
    val scanned get() = boxes.count { it.state == OffloadBoxState.OFF || it.state == OffloadBoxState.SCANNED }
}

class OffloadDocketAdapter : ListAdapter<OffloadDocketRow, OffloadDocketAdapter.VH>(DIFF) {

    private val expanded = mutableSetOf<String>()

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val header: View = v.findViewById(R.id.rowHeader)
        val docketNo: TextView = v.findViewById(R.id.tvDocketNo)
        val sub: TextView = v.findViewById(R.id.tvDocketSub)
        val status: TextView = v.findViewById(R.id.tvStatus)
        val expand: ImageView = v.findViewById(R.id.ivExpand)
        val expected: TextView = v.findViewById(R.id.tvExpected)
        val scanned: TextView = v.findViewById(R.id.tvScanned)
        val progress: LinearProgressIndicator = v.findViewById(R.id.progress)
        val boxes: LinearLayout = v.findViewById(R.id.llBoxes)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_offload_docket, parent, false))

    override fun onBindViewHolder(h: VH, position: Int) {
        val row = getItem(position)
        h.docketNo.text = row.docketNo
        h.sub.text = listOf(row.manifestNo, row.customer).filter { it.isNotBlank() }.joinToString(" · ")
        h.sub.visibility = if (h.sub.text.isNullOrBlank()) View.GONE else View.VISIBLE
        h.expected.text = "Expected ${row.expected}"
        h.scanned.text = "Scanned ${row.scanned}"
        h.progress.setProgressCompat(if (row.expected == 0) 0 else row.scanned * 100 / row.expected, false)

        // status chip
        when {
            row.expected > 0 && row.off == row.expected ->
                chip(h.status, "Done", R.drawable.bg_ol_chip_done, "#15803D")
            row.expected > 0 && row.scanned == row.expected ->
                chip(h.status, "Scanned", R.drawable.bg_ol_chip_done, "#15803D")
            row.scanned > 0 ->
                chip(h.status, "In progress", R.drawable.bg_ol_chip_partial, "#A16207")
            else ->
                chip(h.status, "Pending", R.drawable.bg_ol_chip_pending, "#374151")
        }

        // expandable box list
        val isOpen = row.docketNo in expanded
        h.boxes.visibility = if (isOpen) View.VISIBLE else View.GONE
        h.expand.rotation = if (isOpen) 180f else 0f
        if (isOpen) fillBoxes(h, row)
        h.header.setOnClickListener {
            if (!expanded.add(row.docketNo)) expanded.remove(row.docketNo)
            notifyItemChanged(h.bindingAdapterPosition)
        }
    }

    private fun fillBoxes(h: VH, row: OffloadDocketRow) {
        h.boxes.removeAllViews()
        val ctx = h.itemView.context
        val pad = ctx.resources.getDimensionPixelSize(com.intuit.sdp.R.dimen._3sdp)
        for (b in row.boxes) {
            val (mark, color) = when (b.state) {
                OffloadBoxState.OFF     -> "✓ Off truck" to "#15803D"
                OffloadBoxState.SCANNED -> "● Scanned" to "#4F46E5"
                OffloadBoxState.PENDING -> "○ Pending" to "#6B7280"
                OffloadBoxState.BLOCKED -> "✕ ${b.note.ifBlank { "Can't scan" }}" to "#B91C1C"
            }
            val line = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, pad, 0, pad)
            }
            val code = TextView(ctx).apply {
                text = b.boxCode
                setTextColor(Color.parseColor("#374151"))
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val state = TextView(ctx).apply {
                text = mark
                setTextColor(Color.parseColor(color))
                textSize = 11f
            }
            line.addView(code)
            line.addView(state)
            h.boxes.addView(line)
        }
    }

    private fun chip(tv: TextView, text: String, bg: Int, color: String) {
        tv.text = text
        tv.setBackgroundResource(bg)
        tv.setTextColor(Color.parseColor(color))
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<OffloadDocketRow>() {
            override fun areItemsTheSame(a: OffloadDocketRow, b: OffloadDocketRow) = a.docketNo == b.docketNo
            override fun areContentsTheSame(a: OffloadDocketRow, b: OffloadDocketRow) = a == b
        }
    }
}
