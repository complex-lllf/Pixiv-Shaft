package ceui.pixiv.wearos

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import ceui.lisa.R
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.model.UserPreview
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions

/**
 * 画师搜索结果适配器（官方 M3 卡片行）。
 *
 * <p>数据来自 `/v1/search/user` 的 `user_previews`：每条既是画师，又自带一小段该画师的作品，
 * 所以点开画师时**不需要再发一次请求**（见 [WatchSearchActivity] 的 user 分支）。
 */
class WatchUserAdapter(
    private val onClick: (UserPreview) -> Unit,
) : RecyclerView.Adapter<WatchUserAdapter.Holder>() {

    private val data = ArrayList<UserPreview>()

    fun submit(list: List<UserPreview>) {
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
            .inflate(R.layout.cell_watch_user, parent, false)
        return Holder(view)
    }

    override fun getItemCount(): Int = data.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(data[position])
    }

    inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val avatar: ImageView = itemView.findViewById(R.id.user_avatar)
        private val name: TextView = itemView.findViewById(R.id.user_name)
        private val count: TextView = itemView.findViewById(R.id.user_count)

        fun bind(preview: UserPreview) {
            val user = preview.user
            name.text = user?.name.orEmpty()
            count.text = preview.illusts.size.toString()
            Glide.with(avatar)
                .load(GlideUtil.getHead(user))
                .apply(RequestOptions.circleCropTransform())
                .into(avatar)
            itemView.setOnClickListener { onClick(preview) }
        }
    }
}
