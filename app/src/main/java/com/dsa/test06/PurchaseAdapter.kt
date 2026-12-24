package com.dsa.test06

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

sealed class Row {
    data class Header(val title: String) : Row()
    data class Item(val purchase: Purchase) : Row()
}

class PurchaseAdapter(
    private val onClick: (Purchase) -> Unit,
    private val onLongClick: (Purchase) -> Unit,
    private val onToggleCheck: (Purchase) -> Unit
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
            is Row.Item -> (holder as ItemVH).bind(row.purchase, onClick, onLongClick, onToggleCheck)
        }
    }

    override fun getItemCount(): Int = rows.size

    class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        private val text: TextView = v.findViewById(R.id.headerText)
        fun bind(title: String) { text.text = title }
    }

    class ItemVH(v: View) : RecyclerView.ViewHolder(v) {
        private val thumb: ImageView = v.findViewById(R.id.itemThumb)
        private val check: TextView = v.findViewById(R.id.itemCheck)
        private val name: TextView = v.findViewById(R.id.itemName)
        private val channel: TextView = v.findViewById(R.id.itemChannel)
        private val status: TextView = v.findViewById(R.id.itemStatus)
        private val dday: TextView = v.findViewById(R.id.itemDday)
        private val sub: TextView = v.findViewById(R.id.itemSub)
        private val meta: TextView = v.findViewById(R.id.itemMeta)
        private val priceUsd: TextView = v.findViewById(R.id.itemPriceUsd)
        private val priceKrw: TextView = v.findViewById(R.id.itemPriceKrw)

        private fun pill(tv: TextView, text: String, bg: Int, color: Int) {
            if (text.isBlank()) { tv.visibility = View.GONE; return }
            tv.visibility = View.VISIBLE
            tv.text = text
            tv.setBackgroundResource(bg)
            tv.setTextColor(color)
        }

        private fun shortDate(date: String): String = when {
            date.isBlank() -> "미정"
            date.length >= 10 -> {
                // YYYY-MM-DD → MM/DD (또는 구매일은 YY/MM/DD)
                date.substring(5, 7) + "/" + date.substring(8, 10)
            }
            else -> date
        }

        fun bind(
            p: Purchase,
            onClick: (Purchase) -> Unit,
            onLongClick: (Purchase) -> Unit,
            onToggleCheck: (Purchase) -> Unit
        ) {
            val banner = ImportParser.isUiTextName(p.name)
            ThumbLoader.load(thumb, p.imageUrl, p.name, p.brand, p.store, p.productUrl)

            // 상품명: 버튼/UI 문구는 절대 노출하지 않는다
            name.text = when {
                banner || p.name.isBlank() -> "(상품명 동기화 필요)"
                p.brand.isNotBlank() && !p.name.contains(p.brand) -> p.brand + " " + p.name
                else -> p.name
            }
            name.setTextColor(
                if (banner || p.name.isBlank()) Color.parseColor("#7C8DA8")
                else Color.parseColor("#F5F7FB")
            )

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

            // 두 번째 줄: 면세점 · 지점 · 출국 02/15 16:05 MU268
            sub.text = buildList {
                add(p.store.ifBlank { "면세점 미정" })
                if (p.location.isNotBlank()) add(p.location)
                val dep = buildString {
                    append("출국 " + shortDate(p.pickupDate))
                    if (p.departureTime.isNotBlank()) append(" " + p.departureTime)
                    if (p.flightNo.isNotBlank()) append(" " + p.flightNo)
                }
                add(dep)
            }.joinToString(" · ")

            // 세 번째 줄: 옵션 · 구매 12/22 · 교환권/주문번호 · 수량
            meta.text = buildList {
                if (p.option.isNotBlank()) add(p.option)
                if (p.purchaseDate.isNotBlank()) add("구매 " + shortDate(p.purchaseDate))
                if (p.voucherNo.isNotBlank()) add("교환권 " + p.voucherNo)
                if (p.orderNo.isNotBlank()) add("주문 " + p.orderNo)
                if (p.quantity > 1) add("×" + p.quantity)
            }.joinToString(" · ")
            meta.visibility = if (meta.text.isEmpty()) View.GONE else View.VISIBLE

            // 우측 금액: USD 크게 + KRW 작게
            if (p.priceUsd > 0) {
                priceUsd.text = PurchaseStats.formatUsd(p.priceUsd)
                priceUsd.setTextColor(Color.parseColor("#F6DC9E"))
            } else if (p.priceKrw > 0) {
                priceUsd.text = PurchaseStats.formatKrw(p.priceKrw)
                priceUsd.setTextColor(Color.parseColor("#F6DC9E"))
            } else {
                priceUsd.text = "—"
                priceUsd.setTextColor(Color.parseColor("#7C8DA8"))
            }
            if (p.priceUsd > 0 && p.priceKrw > 0) {
                priceKrw.visibility = View.VISIBLE
                priceKrw.text = PurchaseStats.formatKrw(p.priceKrw)
            } else {
                priceKrw.visibility = View.GONE
            }

            // 원형 체크: 미수령 ↔ 수령완료 토글
            val done = p.isReceived() && !p.isCanceled()
            check.isSelected = done
            check.text = when {
                done -> "✓"
                p.isCanceled() -> "✕"
                else -> ""
            }
            check.setTextColor(
                when {
                    done -> Color.parseColor("#1B1407")
                    p.isCanceled() -> Color.parseColor("#A9B8D0")
                    else -> Color.parseColor("#E8C57A")
                }
            )
            check.contentDescription =
                if (done) "수령완료 → 미수령으로 되돌리기" else "수령완료로 표시"
            check.setOnClickListener { onToggleCheck(p) }

            itemView.alpha = when {
                p.isCanceled() -> 0.55f
                p.isPendingPickup() && days != null && days < 0L -> 0.85f
                else -> 1.0f
            }
            itemView.setOnClickListener { onClick(p) }
            itemView.setOnLongClickListener { onLongClick(p); true }
        }
    }
}
