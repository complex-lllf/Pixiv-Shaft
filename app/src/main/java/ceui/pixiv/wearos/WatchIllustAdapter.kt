package ceui.pixiv.wearos

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import ceui.lisa.R
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.model.Illust
import com.bumptech.glide.Glide

/**
 * 插画卡片适配器（主界面 / 搜索页共用）。
 *
 * <p>卡片本体是 [cell_watch_illust]：官方 `MaterialCardView`（Widget.Material3.CardView.Filled 语义）
 * + 图片 + 底部渐变遮罩 + 标题。图片统一走 `GlideUtil.getMediumImg`（medium 画质，省流量省电）。
 *
 * <p>点击由外部注入 [onClick]，页面自己决定跳新 M3 详情页还是别的。
 */
class WatchIllustAdapter(
    private val onClick: (Illust) -> Unit,
) : RecyclerView.Adapter<WatchIllustAdapter.Holder>() {

    private val data = ArrayList<Illust>()

    fun items(): List<Illust> = ArrayList(data)

    fun submit(list: List<Illust>) {
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

    fun clear() {
        data.clear()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.cell_watch_illust, parent, false)
        return Holder(view)
    }

    override fun getItemCount(): Int = data.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(data[position])
    }

    inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val image: ImageView = itemView.findViewById(R.id.card_image)
        private val title: TextView = itemView.findViewById(R.id.card_title)

        fun bind(illust: Illust) {
            title.text = illust.title.orEmpty()
            Glide.with(image)
                .load(GlideUtil.getMediumImg(illust))
                .centerCrop()
                .into(image)
            itemView.setOnClickListener { onClick(illust) }
        }
    }
}
