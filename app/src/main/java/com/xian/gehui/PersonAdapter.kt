package com.xian.gehui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class PersonAdapter(private val items: List<Person>) : RecyclerView.Adapter<PersonAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val bar: View = view.findViewById(R.id.vBar)
        val dot: View = view.findViewById(R.id.vDot)
        val name: TextView = view.findViewById(R.id.tvName)
        val phone: TextView = view.findViewById(R.id.tvPhone)
        val qq: TextView = view.findViewById(R.id.tvQQ)
        val seat: TextView = view.findViewById(R.id.tvSeat)
        val time: TextView = view.findViewById(R.id.tvTime)
        val status: TextView = view.findViewById(R.id.tvStatus)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_person, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val p = items[position]
        val ctx = holder.itemView.context
        holder.name.text = p.name.ifEmpty { "未填写昵称" }
        holder.phone.text = if (p.phone.isEmpty()) "—" else p.phone
        holder.qq.text = if (p.qq.isEmpty()) "QQ 未填写" else "QQ ${p.qq}"
        holder.seat.text = p.seat.ifEmpty { "待分配" }
        holder.time.text = if (p.checkedIn && p.time.isNotEmpty()) {
            "签到 " + p.time.substring(11)
        } else {
            "报名 " + if (p.time.length >= 16) p.time.substring(5, 16) else p.time
        }

        if (p.checkedIn) {
            holder.status.text = "已签到"
            holder.status.setTextColor(ContextCompat.getColor(ctx, R.color.success))
            holder.dot.setBackgroundResource(R.drawable.bg_dot_done)
            holder.bar.setBackgroundColor(ContextCompat.getColor(ctx, R.color.success))
        } else {
            holder.status.text = "待签到"
            holder.status.setTextColor(ContextCompat.getColor(ctx, R.color.warning))
            holder.dot.setBackgroundResource(R.drawable.bg_dot_pending)
            holder.bar.setBackgroundColor(ContextCompat.getColor(ctx, R.color.accent))
        }
    }

    override fun getItemCount(): Int = items.size
}
