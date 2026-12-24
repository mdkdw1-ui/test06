package com.dsa.test06

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.NumberFormat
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
        private val thumb: ImageView = v.findViewById(R.id.itemThumb)
        private val name: TextView = v.findViewById(R.id.itemName)
        private val detail: TextView = v.findViewById(R.id.itemDetail)
        private val meta: TextView = v.findViewById(R.id.itemMeta)
        private val price: TextView = v.findViewById(R.id.itemPrice)
        private val date: TextView = v.findViewById(R.id.itemDate)

        fun bind(p: Purchase, onClick: (Purchase) -> Unit, onLongClick: (Purchase) -> Unit) {
            ThumbLoader.load(thumb, p.imageUrl, p.name, p.brand)
            name.text = buildString {
                if (p.brand.isNotBlank()) append(p.brand + " ")
                append(p.name.ifBlank { "(상품명 없음)" })
            }
            detail.text = buildString {
                if (p.option.isNotBlank()) append("옵션 " + p.option)
                if (p.status.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(p.status)
                }
                if (p.purchaseDate.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append("구매 " + p.purchaseDate)
                }
            }
            detail.visibility = if (detail.text.isEmpty()) View.GONE else View.VISIBLE
            meta.text = buildString {
                if (p.channel.isNotBlank()) append("[" + p.channel + "] ")
                append(p.store.ifBlank { "면세점 미정" })
                append(" · 수량 " + p.quantity)
                if (p.orderNo.isNotBlank()) append(" · 주문 " + p.orderNo)
            }
            val usd = NumberFormat.getNumberInstance(Locale.US).format(p.priceUsd)
            val krw = NumberFormat.getNumberInstance(Locale.KOREA).format(p.priceKrw.toLong())
            price.text = buildString {
                append("USD " + usd)
                if (p.listPriceUsd > p.priceUsd && p.priceUsd > 0) {
                    val pct = ((1 - p.priceUsd / p.listPriceUsd) * 100).toInt()
                    append(" (정가 $" + Purchase.trimNum(p.listPriceUsd) + ", " + pct + "% 할인)")
                }
                if (p.priceKrw > 0) append(" / ₩" + krw)
            }
            val days = p.daysUntilPickup()
            val dLabel = when {
                days == null -> ""
                days == 0L -> " · D-DAY"
                days > 0L -> " · D-$days"
                else -> " · 출국완료"
            }
            date.text = buildString {
                append("출발 " + p.pickupDate.ifBlank { "미정" })
                if (p.departureTime.isNotBlank()) append(" " + p.departureTime)
                if (p.flightNo.isNotBlank()) append(" · " + p.flightNo)
                append(dLabel)
                if (p.location.isNotBlank()) append(" · " + p.location)
            }
            date.setTextColor(
                when {
                    !p.isReceived() && days == 0L -> Color.parseColor("#DC2626")
                    !p.isReceived() && days != null && days in 1L..3L -> Color.parseColor("#B45309")
                    else -> Color.parseColor("#475569")
                }
            )
            itemView.alpha = when {
                days == 0L -> 1.0f
                days != null && days < 0L -> 0.55f
                else -> 0.96f
            }
            itemView.setOnClickListener { onClick(p) }
            itemView.setOnLongClickListener { onLongClick(p); true }
        }
    }
}
