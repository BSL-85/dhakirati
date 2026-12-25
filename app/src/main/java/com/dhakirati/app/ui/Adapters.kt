package com.dhakirati.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dhakirati.app.R
import com.dhakirati.app.data.db.MemoryEntity
import com.dhakirati.app.data.db.PersonaEntity
import com.dhakirati.app.data.db.ProjectEntity
import com.dhakirati.app.databinding.ItemMemoryBinding
import com.dhakirati.app.databinding.ItemPersonaBinding
import com.dhakirati.app.databinding.ItemProjectBinding

class MemoryAdapter(
    private val onToggle: (MemoryEntity, Boolean) -> Unit,
    private val onEdit: (MemoryEntity) -> Unit,
    private val onDelete: (MemoryEntity) -> Unit
) : ListAdapter<MemoryEntity, MemoryAdapter.VH>(DIFF) {

    class VH(val binding: ItemMemoryBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemMemoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        with(holder.binding) {
            tvMemoryText.text = item.text
            tvMemoryText.alpha = if (item.enabled) 1f else 0.55f

            if (item.tags.isNotBlank()) {
                tvMemoryTags.visibility = View.VISIBLE
                tvMemoryTags.text = item.tags.trim()
            } else {
                tvMemoryTags.visibility = View.GONE
            }

            switchItemEnabled.setOnCheckedChangeListener(null)
            switchItemEnabled.isChecked = item.enabled
            switchItemEnabled.setOnCheckedChangeListener { _, checked ->
                onToggle(item, checked)
            }

            btnEditMemory.setOnClickListener { onEdit(item) }
            btnDeleteMemory.setOnClickListener { onDelete(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<MemoryEntity>() {
            override fun areItemsTheSame(oldItem: MemoryEntity, newItem: MemoryEntity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: MemoryEntity, newItem: MemoryEntity) =
                oldItem == newItem
        }
    }
}

class PersonaAdapter(
    private val onSelect: (PersonaEntity) -> Unit
) : ListAdapter<PersonaEntity, PersonaAdapter.VH>(DIFF) {

    private var activePersonaId: Long = -1L

    fun setActivePersonaId(id: Long) {
        if (activePersonaId == id) return
        activePersonaId = id
        notifyDataSetChanged()
    }

    class VH(val binding: ItemPersonaBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemPersonaBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val ctx = holder.itemView.context
        val isActive = item.id == activePersonaId
        with(holder.binding) {
            tvPersonaEmoji.text = item.emoji
            tvPersonaName.text = item.name
            tvPersonaDesc.text = item.description
            tvPersonaActiveBadge.visibility = if (isActive) View.VISIBLE else View.GONE

            cardPersona.strokeColor = ContextCompat.getColor(
                ctx,
                if (isActive) R.color.primary else R.color.surface_stroke
            )
            cardPersona.strokeWidth = if (isActive) 4 else 2
            cardPersona.setOnClickListener { onSelect(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<PersonaEntity>() {
            override fun areItemsTheSame(oldItem: PersonaEntity, newItem: PersonaEntity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: PersonaEntity, newItem: PersonaEntity) =
                oldItem == newItem
        }
    }
}

class ProjectAdapter(
    private val onToggleActive: (ProjectEntity) -> Unit,
    private val onEdit: (ProjectEntity) -> Unit,
    private val onDelete: (ProjectEntity) -> Unit
) : ListAdapter<ProjectEntity, ProjectAdapter.VH>(DIFF) {

    private var activeProjectId: Long = -1L

    fun setActiveProjectId(id: Long) {
        if (activeProjectId == id) return
        activeProjectId = id
        notifyDataSetChanged()
    }

    class VH(val binding: ItemProjectBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemProjectBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val ctx = holder.itemView.context
        val isActive = item.id == activeProjectId
        with(holder.binding) {
            tvProjectName.text = item.name
            if (item.instructions.isNotBlank()) {
                tvProjectInstructions.visibility = View.VISIBLE
                tvProjectInstructions.text = item.instructions.trim()
            } else {
                tvProjectInstructions.visibility = View.GONE
            }

            val linkedCount = item.parsedMemoryIds().size
            tvProjectMemoryCount.text = ctx.getString(R.string.project_memories_count_fmt, linkedCount)

            tvProjectBadge.visibility = if (isActive) View.VISIBLE else View.GONE
            btnToggleProject.text = ctx.getString(
                if (isActive) R.string.project_deactivate else R.string.project_activate
            )

            cardProject.strokeColor = ContextCompat.getColor(
                ctx,
                if (isActive) R.color.primary else R.color.surface_stroke
            )
            cardProject.strokeWidth = if (isActive) 4 else 2

            btnToggleProject.setOnClickListener { onToggleActive(item) }
            btnEditProject.setOnClickListener { onEdit(item) }
            btnDeleteProject.setOnClickListener { onDelete(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ProjectEntity>() {
            override fun areItemsTheSame(oldItem: ProjectEntity, newItem: ProjectEntity) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: ProjectEntity, newItem: ProjectEntity) =
                oldItem == newItem
        }
    }
}
