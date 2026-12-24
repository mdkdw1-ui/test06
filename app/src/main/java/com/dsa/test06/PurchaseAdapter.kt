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
        private val channel: TextView = v.findViewById(R.id.itemChannel)
        private val status: TextView = v.findViewById(R.id.itemStatus)
        private val dday: TextView = v.findViewById(R.id.itemDday)
        private val detail: TextView = v.findViewById(R.id.itemDetail)
        private val meta: TextView = v.findViewById(R.id.itemMeta)
        private val price: TextView = v.findViewById(R.id.itemPrice)
        private val date: TextView = v.findViewById(R.id.itemDate)

        private fun pill(tv: TextView, text: String, bg: Int, color: Int) {
            if (text.isBlank()) { tv.visibility = View.GONE; return }
            tv.visibility = View.VISIBLE
            tv.text = text
            tv.setBackgroundResource(bg)
            tv.setTextColor(color)
        }

        fun bind(p: Purchase, onClick: (Purchase) -> Unit, onLongClick: (Purchase) -> Unit) {
            ThumbLoader.load(thumb, p.imageUrl, p.name, p.brand)
            name.text = buildString {
                if (p.brand.isNotBlank()) append(p.brand + " ")
                append(p.name.ifBlank { "(상품명 없음)" })
            }

            // 구분 배지 (온라인/오프라인/출국장/입국장)
            when (p.channel) {
                "온라인" -> pill(channel, "온라인", R.drawable.bg_pill_online, Color.parseColor("#93C5FD"))
                "오프라인" -> pill(channel, "오프라인", R.drawable.bg_pill_offline, Color.parseColor("#C4B5FD"))
                "출국장" -> pill(channel, "출국장", R.drawable.bg_pill_dep, Color.parseColor("#FCD34D"))
                "입국장" -> pill(channel, "입국장", R.drawable.bg_pill_arr, Color.parseColor("#F9A8D4"))
                "오프라인 입국장" -> pill(channel, "오프라인 입국장", R.drawable.bg_pill_arr, Color.parseColor("#F9A8D4"))
                else -> pill(channel, p.channel, R.drawable.bg_pill_neutral, Color.parseColor("#A9B8D0"))
            }

            // 상태 배지
            when {
                p.status.isBlank() -> pill(status, "", R.drawable.bg_pill_neutral, Color.WHITE)
                p.isCanceled() -> pill(status, p.status, R.drawable.bg_pill_cancel, Color.parseColor("#F87171"))
                p.isReceived() -> pill(status, p.status, R.drawable.bg_pill_received, Color.parseColor("#4ADE80"))
                else -> pill(status, p.status, R.drawable.bg_pill_active, Color.parseColor("#7DD3FC"))
            }

            // D-day 배지
            val days = p.daysUntilPickup()
            when {
                p.isReceived() || days == null -> pill(dday, "", R.drawable.bg_pill_neutral, Color.WHITE)
                days == 0L -> pill(dday, "D-DAY", R.drawable.bg_pill_dday, Color.parseColor("#FCA5A5"))
                days in 1L..3L -> pill(dday, "D-$days", R.drawable.bg_pill_soon, Color.parseColor("#FBBF24"))
                days < 0L -> pill(dday, "출국 지남", R.drawable.bg_pill_neutral, Color.parseColor("#A9B8D0"))
                else -> pill(dday, "D-$days", R.drawable.bg_pill_neutral, Color.parseColor("#A9B8D0"))
            }

            detail.text = buildString {
                if (p.option.isNotBlank()) append("옵션 " + p.option)
                if (p.purchaseDate.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append("구매 " + p.purchaseDate)
                }
            }
            detail.visibility = if (detail.text.isEmpty()) View.GONE else View.VISIBLE

            meta.text = buildString {
                append(p.store.ifBlank { "면세점 미정" })
                if (p.quantity > 1) append(" · 수량 " + p.quantity)
                if (p.orderNo.isNotBlank()) append(" · 주문 " + p.orderNo)
                if (p.voucherNo.isNotBlank()) append(" · 교환권 " + p.voucherNo)
            }

            price.text = buildString {
                if (p.priceUsd <= 0 && p.priceKrw <= 0) {
                    append("가격 미확인")
                    return@buildString
                }
                if (p.priceUsd > 0) {
                    append("USD " + NumberFormat.getNumberInstance(Locale.US).format(p.priceUsd))
                    if (p.listPriceUsd > p.priceUsd) {
                        val pct = ((1 - p.priceUsd / p.listPriceUsd) * 100).toInt()
                        append("  (정가 $" + Purchase.trimNum(p.listPriceUsd) + ", " + pct + "% 할인)")
                    }
                }
                if (p.priceKrw > 0) {
                    if (p.priceUsd > 0) append("  /  ")
                    append("₩" + NumberFormat.getNumberInstance(Locale.KOREA).format(p.priceKrw.toLong()))
                }
            }
            price.setTextColor(if (p.priceUsd <= 0 && p.priceKrw <= 0) Color.parseColor("#7C8DA8") else Color.parseColor("#F6DC9E"))

            date.text = buildString {
                append("출발 " + p.pickupDate.ifBlank { "미정" })
                if (p.departureTime.isNotBlank()) append(" " + p.departureTime)
                if (p.flightNo.isNotBlank()) append(" · " + p.flightNo)
                if (p.location.isNotBlank()) append(" · 📍" + p.location)
            }
            date.setTextColor(
                when {
                    p.isPendingPickup() && days == 0L -> Color.parseColor("#FCA5A5")
                    p.isPendingPickup() && days != null && days in 1L..3L -> Color.parseColor("#FBBF24")
                    else -> Color.parseColor("#A9B8D0")
                }
            )
            itemView.alpha = when {
                p.isCanceled() -> 0.55f
                p.status.isBlank() && p.isReceived() -> 0.7f
                days != null && days < 0L && !p.isReceived() -> 0.8f
                else -> 1.0f
            }
            itemView.setOnClickListener { onClick(p) }
            itemView.setOnLongClickListener { onLongClick(p); true }
        }
    }
}
