package com.dsa.test06

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale

class PurchaseAdapter(
private val onClick: (Purchase) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

private var items: List<Any> = emptyList()

fun submit(list: List<Purchase>, group: Boolean) {
if (!group) {
items = list
notifyDataSetChanged()
return
}
val today = LocalDate.now().toString()
val groups = list.groupBy { it.pickupDate.ifBlank { "미정" } }
val sortedDates = groups.keys.sortedWith { a, b ->
val ta = priority(a, today)
val tb = priority(b, today)
if (ta != tb) ta.compareTo(tb)
else if (ta == 2) b.compareTo(a)
else a.compareTo(b)
}
val out = mutableListOf<Any>()
sortedDates.forEach { d ->
out.add(d)
groups[d]?.sortedByDescending { it.priceUsd }?.let { out.addAll(it) }
}
items = out
notifyDataSetChanged()
}

private fun priority(date: String, today: String): Int = when {
date == today -> 0
date == "미정" -> 3
date > today -> 1
else -> 2
}

override fun getItemViewType(position: Int): Int = if (items[position] is String) 0 else 1

override fun getItemCount(): Int = items.size

override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
val inflater = LayoutInflater.from(parent.context)
return if (viewType == 0) {
HeaderVH(inflater.inflate(R.layout.item_header, parent, false))
} else {
ItemVH(inflater.inflate(R.layout.item_purchase, parent, false))
}
}

override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
when (holder) {
is HeaderVH -> {
val date = items[position] as String
val today = LocalDate.now().toString()
holder.text.text = when {
date == today -> "$date · 오늘"
date == "미정" -> "수령일 미정"
else -> date
}
}
is ItemVH -> {
val p = items[position] as Purchase
holder.bind(p, onClick)
}
}
}

class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
val text: TextView = v.findViewById(R.id.headerText)
}

class ItemVH(v: View) : RecyclerView.ViewHolder(v) {
val name: TextView = v.findViewById(R.id.itemName)
val meta: TextView = v.findViewById(R.id.itemMeta)
val price: TextView = v.findViewById(R.id.itemPrice)
val date: TextView = v.findViewById(R.id.itemDate)

fun bind(p: Purchase, onClick: (Purchase) -> Unit) {
name.text = p.name.ifBlank { "(이름 없음)" }
meta.text = buildString {
append(p.store.ifBlank { "면세점 미정" })
if (p.orderNo.isNotBlank()) append(" · 
𝑝
.
𝑜
𝑟
𝑑
𝑒
𝑟
𝑁
𝑜
"
)
𝑎
𝑝
𝑝
𝑒
𝑛
𝑑
(
"
⋅
수량
p.orderNo")append("⋅수량{p.quantity}")
}
val u = NumberFormat.getNumberInstance(Locale.US).format(p.priceUsd)
val k = NumberFormat.getNumberInstance(Locale.KOREA).format(p.priceKrw.toLong())
price.text = "USD 
𝑢
/
₩
u/₩k"
date.text = buildString {
append(p.pickupDate.ifBlank { "수령일 미정" })
if (p.flightNo.isNotBlank()) append(" · 
𝑝
.
𝑓
𝑙
𝑖
𝑔
ℎ
𝑡
𝑁
𝑜
"
)
𝑖
𝑓
(
𝑝
.
𝑙
𝑜
𝑐
𝑎
𝑡
𝑖
𝑜
𝑛
.
𝑖
𝑠
𝑁
𝑜
𝑡
𝐵
𝑙
𝑎
𝑛
𝑘
(
)
)
𝑎
𝑝
𝑝
𝑒
𝑛
𝑑
(
"
⋅
p.flightNo")if(p.location.isNotBlank())append("⋅{p.location}")
}

val today = LocalDate.now().toString()
val isToday = p.pickupDate == today
val isPast = p.pickupDate.isNotBlank() && p.pickupDate < today
itemView.alpha = if (isPast) 0.5f else 1.0f

val cv = itemView as? MaterialCardView
if (cv != null) {
val bg = if (isToday) {
MaterialColors.getColor(cv, com.google.android.material.R.attr.colorPrimaryContainer)
} else {
MaterialColors.getColor(cv, com.google.android.material.R.attr.colorSurfaceContainerLow)
}
cv.setCardBackgroundColor(bg)
}
itemView.setOnClickListener { onClick(p) }
}
}
}
