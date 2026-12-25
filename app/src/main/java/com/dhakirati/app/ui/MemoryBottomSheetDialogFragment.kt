package com.dhakirati.app.ui

import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.dhakirati.app.DhakiratiApp
import com.dhakirati.app.R
import com.dhakirati.app.data.db.MemoryEntity
import com.dhakirati.app.data.db.PersonaEntity
import com.dhakirati.app.data.db.ProjectEntity
import com.dhakirati.app.data.prefs.AppSettings
import com.dhakirati.app.data.prefs.SettingsDataStore
import com.dhakirati.app.databinding.BottomSheetMemoryBinding
import com.dhakirati.app.databinding.DialogMemoryEditBinding
import com.dhakirati.app.databinding.DialogProjectEditBinding
import com.dhakirati.app.web.InjectionPayloadBuilder
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MemoryBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private var _binding: BottomSheetMemoryBinding? = null
    private val binding get() = _binding!!

    private lateinit var app: DhakiratiApp
    private lateinit var memoryAdapter: MemoryAdapter
    private lateinit var personaAdapter: PersonaAdapter
    private lateinit var projectAdapter: ProjectAdapter

    private var latestSettings = AppSettings()
    private var allMemories: List<MemoryEntity> = emptyList()
    private var allProjects: List<ProjectEntity> = emptyList()
    private var allPersonas: List<PersonaEntity> = emptyList()
    private var searchQuery: String = ""
    private var instructionsFieldInitialized = false
    private var suppressSwitchCallbacks = false

    override fun getTheme(): Int = R.style.Theme_Dhakirati_BottomSheetDialog

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.let {
                BottomSheetBehavior.from(it).apply {
                    state = BottomSheetBehavior.STATE_EXPANDED
                    skipCollapsed = true
                }
            }
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetMemoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app = requireActivity().application as DhakiratiApp

        setupAdapters()
        setupTabs()
        setupHeaderControls()
        setupMemoryTab()
        setupInstructionsTab()
        setupProjectsTab()
        observeState()
    }

    private fun setupAdapters() {
        memoryAdapter = MemoryAdapter(
            onToggle = { item, enabled ->
                lifecycleScope.launch(Dispatchers.IO) {
                    app.database.memoryDao().update(item.copy(enabled = enabled))
                }
            },
            onEdit = { item -> showMemoryDialog(item) },
            onDelete = { item -> confirmDeleteMemory(item) }
        )
        binding.rvMemories.layoutManager = LinearLayoutManager(requireContext())
        binding.rvMemories.adapter = memoryAdapter

        personaAdapter = PersonaAdapter { persona -> onPersonaClicked(persona) }
        binding.rvPersonas.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPersonas.adapter = personaAdapter

        projectAdapter = ProjectAdapter(
            onToggleActive = { project -> toggleProjectActive(project) },
            onEdit = { project -> showProjectDialog(project) },
            onDelete = { project -> confirmDeleteProject(project) }
        )
        binding.rvProjects.layoutManager = LinearLayoutManager(requireContext())
        binding.rvProjects.adapter = projectAdapter
    }

    private fun setupTabs() {
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                val pos = tab?.position ?: 0
                binding.tabContainerMemory.visibility = if (pos == 0) View.VISIBLE else View.GONE
                binding.tabContainerInstructions.visibility = if (pos == 1) View.VISIBLE else View.GONE
                binding.tabContainerProjects.visibility = if (pos == 2) View.VISIBLE else View.GONE
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) = Unit
            override fun onTabReselected(tab: TabLayout.Tab?) = Unit
        })
    }

    private fun setupHeaderControls() {
        binding.switchMemoryEnabled.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            lifecycleScope.launch(Dispatchers.IO) {
                app.settingsStore.setMemoryEnabled(checked)
            }
        }

        binding.switchAutoInject.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            lifecycleScope.launch(Dispatchers.IO) {
                app.settingsStore.setAutoInject(checked)
            }
        }

        binding.btnSettings.setOnClickListener {
            showSettingsDialog()
        }
    }

    private fun setupMemoryTab() {
        binding.btnAddMemory.setOnClickListener {
            showMemoryDialog(null)
        }

        binding.etSearchMemory.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                renderMemories()
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setupInstructionsTab() {
        binding.etInstructions.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val len = s?.length ?: 0
                binding.tvInstructionsCounter.text = getString(R.string.instructions_counter_fmt, len)
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.btnSaveInstructions.setOnClickListener {
            val text = binding.etInstructions.text?.toString()?.trim().orEmpty()
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    app.settingsStore.setInstructions(text)
                }
                Toast.makeText(requireContext(), R.string.instructions_saved, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnClearInstructions.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.instructions_clear)
                .setMessage(R.string.instructions_clear_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.confirm) { _, _ ->
                    binding.etInstructions.setText("")
                    lifecycleScope.launch(Dispatchers.IO) {
                        app.settingsStore.setInstructions("")
                    }
                }
                .show()
        }

        binding.btnPreviewInjection.setOnClickListener {
            val activeProject = allProjects.find { it.id == latestSettings.activeProjectId }
            val activePersona = allPersonas.find { it.id == latestSettings.activePersonaId }
            val draftSettings = latestSettings.copy(
                instructions = binding.etInstructions.text?.toString()?.trim().orEmpty()
            )
            val preview = InjectionPayloadBuilder.buildReadablePreview(
                draftSettings,
                allMemories,
                activeProject,
                activePersona
            )
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.instructions_preview_title)
                .setMessage(preview)
                .setPositiveButton(R.string.close, null)
                .show()
        }
    }

    private fun setupProjectsTab() {
        binding.btnAddProject.setOnClickListener {
            showProjectDialog(null)
        }
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    app.settingsStore.settingsFlow,
                    app.database.memoryDao().observeAll(),
                    app.database.projectDao().observeAll(),
                    app.database.personaDao().observeAll()
                ) { settings, memories, projects, personas ->
                    Quad(settings, memories, projects, personas)
                }.collect { (settings, memories, projects, personas) ->
                    latestSettings = settings
                    allMemories = memories
                    allProjects = projects
                    allPersonas = personas

                    suppressSwitchCallbacks = true
                    binding.switchMemoryEnabled.isChecked = settings.memoryEnabled
                    binding.switchAutoInject.isChecked = settings.autoInject
                    suppressSwitchCallbacks = false

                    val active = settings.autoInject
                    binding.tvInjectionStatus.text = getString(
                        if (active) R.string.status_active else R.string.status_paused
                    )
                    binding.tvInjectionStatus.setBackgroundResource(
                        if (active) R.drawable.bg_status_active else R.drawable.bg_status_paused
                    )
                    binding.tvInjectionStatus.setTextColor(
                        ContextCompat.getColor(
                            requireContext(),
                            if (active) R.color.success else R.color.warning
                        )
                    )

                    if (!instructionsFieldInitialized) {
                        instructionsFieldInitialized = true
                        binding.etInstructions.setText(settings.instructions)
                        binding.tvInstructionsCounter.text = getString(
                            R.string.instructions_counter_fmt,
                            settings.instructions.length
                        )
                    }

                    renderMemories()
                    renderPersonas()
                    renderProjects()
                }
            }
        }
    }

    private fun renderMemories() {
        val enabledCount = allMemories.count { it.enabled }
        binding.tvMemoryCount.text = getString(
            R.string.memory_count_fmt,
            allMemories.size,
            enabledCount
        )

        val filtered = if (searchQuery.isEmpty()) {
            allMemories
        } else {
            val q = searchQuery.lowercase(Locale("ar"))
            allMemories.filter {
                it.text.lowercase(Locale("ar")).contains(q) ||
                    it.tags.lowercase(Locale("ar")).contains(q)
            }
        }

        memoryAdapter.submitList(filtered)
        binding.tvMemoryEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        binding.rvMemories.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun renderPersonas() {
        personaAdapter.setActivePersonaId(latestSettings.activePersonaId)
        personaAdapter.submitList(allPersonas)
    }

    private fun renderProjects() {
        val activeProject = allProjects.find { it.id == latestSettings.activeProjectId }
        binding.tvActiveProjectBanner.text = if (activeProject != null) {
            getString(R.string.project_activated_fmt, activeProject.name)
        } else {
            getString(R.string.project_general_mode)
        }
        projectAdapter.setActiveProjectId(latestSettings.activeProjectId)
        projectAdapter.submitList(allProjects)
        binding.tvProjectsEmpty.visibility = if (allProjects.isEmpty()) View.VISIBLE else View.GONE
        binding.rvProjects.visibility = if (allProjects.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun onPersonaClicked(persona: PersonaEntity) {
        val isAlreadyActive = latestSettings.activePersonaId == persona.id
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                app.settingsStore.setActivePersonaId(if (isAlreadyActive) -1L else persona.id)
            }
            val msg = if (isAlreadyActive) {
                getString(R.string.persona_cleared)
            } else {
                getString(R.string.persona_applied_fmt, persona.name)
            }
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleProjectActive(project: ProjectEntity) {
        val isCurrentlyActive = latestSettings.activeProjectId == project.id
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                app.settingsStore.setActiveProjectId(if (isCurrentlyActive) -1L else project.id)
            }
            val msg = if (isCurrentlyActive) {
                getString(R.string.project_deactivated)
            } else {
                getString(R.string.project_activated_fmt, project.name)
            }
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showMemoryDialog(existing: MemoryEntity?) {
        val dialogBinding = DialogMemoryEditBinding.inflate(layoutInflater)
        if (existing != null) {
            dialogBinding.etMemoryText.setText(existing.text)
            dialogBinding.etMemoryTags.setText(existing.tags)
            dialogBinding.switchMemoryDialogEnabled.isChecked = existing.enabled
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (existing == null) R.string.memory_add_title else R.string.memory_edit_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val text = dialogBinding.etMemoryText.text?.toString()?.trim().orEmpty()
                val tags = dialogBinding.etMemoryTags.text?.toString()?.trim().orEmpty()
                val enabled = dialogBinding.switchMemoryDialogEnabled.isChecked

                if (text.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.memory_required, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        if (existing == null) {
                            app.database.memoryDao().insert(
                                MemoryEntity(text = text, tags = tags, enabled = enabled)
                            )
                        } else {
                            app.database.memoryDao().update(
                                existing.copy(text = text, tags = tags, enabled = enabled)
                            )
                        }
                    }
                    Toast.makeText(requireContext(), R.string.memory_saved, Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun confirmDeleteMemory(memory: MemoryEntity) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete)
            .setMessage(R.string.memory_delete_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        app.database.memoryDao().delete(memory)
                    }
                    Toast.makeText(requireContext(), R.string.memory_deleted, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun showProjectDialog(existing: ProjectEntity?) {
        val dialogBinding = DialogProjectEditBinding.inflate(layoutInflater)
        val selectedIds = existing?.parsedMemoryIds()?.toMutableSet() ?: mutableSetOf()

        if (existing != null) {
            dialogBinding.etProjectName.setText(existing.name)
            dialogBinding.etProjectInstructions.setText(existing.instructions)
        }

        if (allMemories.isEmpty()) {
            val emptyTv = TextView(requireContext()).apply {
                text = getString(R.string.project_no_memories)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                textSize = 13f
            }
            dialogBinding.llMemoryCheckboxes.addView(emptyTv)
        } else {
            allMemories.forEach { mem ->
                val cb = CheckBox(requireContext()).apply {
                    text = mem.text.take(80) + if (mem.text.length > 80) "..." else ""
                    isChecked = selectedIds.contains(mem.id)
                    layoutDirection = View.LAYOUT_DIRECTION_RTL
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) selectedIds.add(mem.id) else selectedIds.remove(mem.id)
                    }
                }
                dialogBinding.llMemoryCheckboxes.addView(cb)
            }
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (existing == null) R.string.projects_add_title else R.string.projects_edit_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val name = dialogBinding.etProjectName.text?.toString()?.trim().orEmpty()
                val instructions = dialogBinding.etProjectInstructions.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) {
                    Toast.makeText(requireContext(), R.string.project_name_required, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val encodedIds = ProjectEntity.encodeMemoryIds(selectedIds)
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        if (existing == null) {
                            app.database.projectDao().insert(
                                ProjectEntity(
                                    name = name,
                                    instructions = instructions,
                                    memoryIds = encodedIds
                                )
                            )
                        } else {
                            app.database.projectDao().update(
                                existing.copy(
                                    name = name,
                                    instructions = instructions,
                                    memoryIds = encodedIds
                                )
                            )
                        }
                    }
                    Toast.makeText(requireContext(), R.string.project_saved, Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun confirmDeleteProject(project: ProjectEntity) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete)
            .setMessage(R.string.project_delete_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        if (latestSettings.activeProjectId == project.id) {
                            app.settingsStore.setActiveProjectId(-1L)
                        }
                        app.database.projectDao().delete(project)
                    }
                    Toast.makeText(requireContext(), R.string.project_deleted, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun showSettingsDialog() {
        val firstTurnLabel = if (latestSettings.injectOnlyFirstTurn) {
            "✓ ${getString(R.string.settings_first_turn_only)}"
        } else {
            "○ ${getString(R.string.settings_first_turn_only)}"
        }

        val items = arrayOf(
            getString(R.string.settings_lang_label),
            firstTurnLabel,
            getString(R.string.settings_last_injection),
            getString(R.string.settings_reload_page),
            getString(R.string.settings_replay_onboarding),
            getString(R.string.settings_clear_all)
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_title)
            .setItems(items) { _, which ->
                when (which) {
                    1 -> lifecycleScope.launch(Dispatchers.IO) {
                        app.settingsStore.setInjectOnlyFirstTurn(!latestSettings.injectOnlyFirstTurn)
                    }
                    2 -> showLastInjectionDialog()
                    3 -> {
                        (activity as? MainActivity)?.reloadDeepSeek()
                        dismiss()
                    }
                    4 -> {
                        startActivity(Intent(requireContext(), OnboardingActivity::class.java))
                        dismiss()
                    }
                    5 -> confirmClearAllData()
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showLastInjectionDialog() {
        val event = (activity as? MainActivity)?.lastInjectionEvent
        val message = if (event == null) {
            getString(R.string.last_injection_none)
        } else {
            val sdf = SimpleDateFormat("HH:mm:ss", Locale("ar"))
            val time = sdf.format(Date(event.timestamp))
            buildString {
                appendLine(getString(R.string.injection_count_fmt, event.count))
                appendLine("الوقت: $time")
                appendLine("الذاكرات المحقونة: ${event.memoryCount}")
                appendLine("التعليمات الدائمة: ${if (event.hasInstructions) "نعم" else "لا"}")
                if (event.projectName.isNotBlank()) appendLine("المشروع: ${event.projectName}")
                if (event.personaName.isNotBlank()) appendLine("الشخصية: ${event.personaName}")
                appendLine()
                appendLine("معاينة مختصرة:")
                append(event.preview)
            }
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.last_injection_title)
            .setMessage(message)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private fun confirmClearAllData() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_clear_all)
            .setMessage(R.string.settings_clear_warning)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.confirm) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        app.database.memoryDao().deleteAll()
                        app.database.projectDao().deleteAll()
                        app.settingsStore.clearUserData()
                    }
                    binding.etInstructions.setText("")
                    Toast.makeText(requireContext(), R.string.settings_cleared_toast, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
