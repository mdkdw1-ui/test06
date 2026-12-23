package com.dsa.test06

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale

sealed class Row {
    data class Header(val title: String) : Row()
    data class Item(val purchase: Purchase) : Row()
}

class PurchaseAdapter(
    private val onClick: (Purchase) -> Unit,
    private val onLongClick: (Purchase) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var rows: List<Row> = emptyList()

    fun submit(newRows: List<Row>) {
        rows = newRows
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int =
        if (rows[position] is Row.Header) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == 0) {
            HeaderVH(inflater.inflate(R.layout.item_header, parent, false))
        } else {
            ItemVH(inflater.inflate(R.layout.item_purchase, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderVH).bind(row.title)
            is Row.Item -> (holder as ItemVH).bind(row.purchase, onClick, onLongClick)
        }
    }

    override fun getItemCount(): Int = rows.size

    class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        private val text: TextView = v.findViewById(R.id.headerText)
        fun bind(title: String) { text.text = title }
    }

    class ItemVH(v: View) : RecyclerView.ViewHolder(v) {
        private val name: TextView = v.findViewById(R.id.itemName)
        private val meta: TextView = v.findViewById(R.id.itemMeta)
        private val price: TextView = v.findViewById(R.id.itemPrice)
        private val date: TextView = v.findViewById(R.id.itemDate)

        fun bind(p: Purchase, onClick: (Purchase) -> Unit, onLongClick: (Purchase) -> Unit) {
            name.text = p.name.ifBlank { "(이름 없음)" }
            meta.text = buildString {
                append(p.store.ifBlank { "면세점 미정" })
                if (p.orderNo.isNotBlank()) append(" · " + p.orderNo)
                append(" · 수량 " + p.quantity)
            }
            val usd = NumberFormat.getNumberInstance(Locale.US).format(p.priceUsd)
            val krw = NumberFormat.getNumberInstance(Locale.KOREA).format(p.priceKrw.toLong())
            price.text = "USD " + usd + " / ₩" + krw
            date.text = buildString {
                append(p.pickupDate.ifBlank { "수령일 미정" })
                if (p.flightNo.isNotBlank()) append(" · " + p.flightNo)
                if (p.location.isNotBlank()) append(" · " + p.location)
            }
            val today = LocalDate.now().toString()
            itemView.alpha = when {
                p.pickupDate == today -> 1.0f
                p.pickupDate.isNotBlank() && p.pickupDate < today -> 0.45f
                else -> 0.85f
            }
            itemView.setOnClickListener { onClick(p) }
            itemView.setOnLongClickListener { onLongClick(p); true }
        }
    }
}
