package com.hieu.edgegesture.ui

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.hieu.edgegesture.action.AppEntry
import com.hieu.edgegesture.action.UsageStatsHelper
import java.util.concurrent.Executors

/** Reusable app chooser supporting single-app launch selection and multi-app exclusion. */
object AppPickerDialog {

    private val loaderExecutor = Executors.newSingleThreadExecutor()

    fun showSingleSelect(
        context: Context,
        title: String,
        onSelected: (AppEntry) -> Unit,
    ) {
        showInternal(
            context = context,
            title = title,
            multiSelect = false,
            initialSelected = emptySet(),
            onSingle = onSelected,
            onMulti = null,
        )
    }

    fun showMultiSelect(
        context: Context,
        title: String,
        initialSelected: Set<String>,
        onConfirmed: (Set<String>) -> Unit,
    ) {
        showInternal(
            context = context,
            title = title,
            multiSelect = true,
            initialSelected = initialSelected,
            onSingle = null,
            onMulti = onConfirmed,
        )
    }

    private fun showInternal(
        context: Context,
        title: String,
        multiSelect: Boolean,
        initialSelected: Set<String>,
        onSingle: ((AppEntry) -> Unit)?,
        onMulti: ((Set<String>) -> Unit)?,
    ) {
        val density = context.resources.displayMetrics.density
        val selectedSet = initialSelected.toMutableSet()
        var allApps: List<AppEntry> = emptyList()
        var filteredApps: List<AppEntry> = emptyList()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16f * density).toInt()
            setPadding(p, (8f * density).toInt(), p, 0)
        }

        val searchBox = EditText(context).apply {
            hint = "Tìm tên ứng dụng..."
            maxLines = 1
        }
        val statusText = TextView(context).apply {
            text = "Đang tải danh sách ứng dụng..."
            setPadding(0, (12f * density).toInt(), 0, (12f * density).toInt())
        }
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (340f * density).toInt(),
            )
        }

        root.addView(searchBox)
        root.addView(statusText)
        root.addView(recycler)

        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(root)
            .setNegativeButton("Đóng", null)

        if (multiSelect) {
            builder.setPositiveButton("Lưu (${selectedSet.size})") { _, _ ->
                onMulti?.invoke(selectedSet)
            }
        }

        val dialog = builder.show()
        val positiveButton = if (multiSelect) dialog.getButton(AlertDialog.BUTTON_POSITIVE) else null

        class AppAdapter : RecyclerView.Adapter<AppAdapter.Holder>() {
            inner class Holder(
                val row: LinearLayout,
                val icon: ImageView,
                val label: TextView,
                val pkg: TextView,
                val check: CheckBox?,
            ) : RecyclerView.ViewHolder(row)

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
                val row = LinearLayout(parent.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val pv = (8f * density).toInt()
                    setPadding(0, pv, 0, pv)
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT,
                    )
                }
                val icon = ImageView(parent.context).apply {
                    val s = (34f * density).toInt()
                    layoutParams = LinearLayout.LayoutParams(s, s).apply {
                        marginEnd = (12f * density).toInt()
                    }
                }
                val col = LinearLayout(parent.context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val label = TextView(parent.context).apply {
                    textSize = 14.5f
                    maxLines = 1
                }
                val pkg = TextView(parent.context).apply {
                    textSize = 11.5f
                    alpha = 0.65f
                    maxLines = 1
                }
                col.addView(label)
                col.addView(pkg)
                row.addView(icon)
                row.addView(col)
                val check = if (multiSelect) {
                    CheckBox(parent.context).apply { isClickable = false }.also { row.addView(it) }
                } else {
                    null
                }
                return Holder(row, icon, label, pkg, check)
            }

            override fun getItemCount(): Int = filteredApps.size

            override fun onBindViewHolder(holder: Holder, position: Int) {
                val item = filteredApps[position]
                holder.icon.setImageDrawable(item.icon)
                holder.label.text = item.label
                holder.pkg.text = item.packageName
                holder.check?.isChecked = item.packageName in selectedSet
                holder.row.setOnClickListener {
                    if (multiSelect) {
                        if (item.packageName in selectedSet) {
                            selectedSet.remove(item.packageName)
                        } else {
                            selectedSet.add(item.packageName)
                        }
                        holder.check?.isChecked = item.packageName in selectedSet
                        positiveButton?.text = "Lưu (${selectedSet.size})"
                    } else {
                        dialog.dismiss()
                        onSingle?.invoke(item)
                    }
                }
            }
        }

        val adapter = AppAdapter()
        recycler.adapter = adapter

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString()?.trim()?.lowercase().orEmpty()
                filteredApps = if (query.isEmpty()) {
                    allApps
                } else {
                    allApps.filter {
                        it.label.lowercase().contains(query) || it.packageName.lowercase().contains(query)
                    }
                }
                adapter.notifyDataSetChanged()
            }
        })

        loaderExecutor.execute {
            val loaded = UsageStatsHelper.getAllInstalledLaunchableApps(context)
            root.post {
                allApps = loaded
                filteredApps = loaded
                statusText.visibility = android.view.View.GONE
                adapter.notifyDataSetChanged()
            }
        }
    }
}
